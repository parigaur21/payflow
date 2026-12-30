package com.payflow.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.payflow.PostgresTestConfig;
import com.payflow.auth.AuthService;
import com.payflow.auth.TokenService;
import com.payflow.auth.User;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class PaymentApiTest {

    @Autowired MockMvc mvc;
    @Autowired AuthService auth;
    @Autowired TokenService tokens;
    @Autowired JdbcTemplate db;

    User asha;
    User ravi;

    @BeforeEach
    void createTwoUsers() {
        asha = newUser("Asha");
        ravi = newUser("Ravi");
    }

    @Test
    void retryWithSameKeyPaysOnce() throws Exception {
        topUp(asha, 1000);
        String key = newKey();
        String first = transfer(asha, ravi, 300, key).andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "false")).andReturn().getResponse().getContentAsString();
        String second = transfer(asha, ravi, 300, key).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true")).andReturn().getResponse().getContentAsString();
        assertThat(id(second)).isEqualTo(id(first));
        assertBalance(asha, 700);
        assertBalance(ravi, 300);
    }

    @Test
    void sameKeyForDifferentRequestIsRefused() throws Exception {
        topUp(asha, 1000);
        String key = newKey();
        transfer(asha, ravi, 300, key).andExpect(status().isCreated());
        transfer(asha, ravi, 301, key).andExpect(status().isConflict());
        assertBalance(asha, 700);
    }

    @Test
    void twoUsersMayUseTheSameKey() throws Exception {
        String key = newKey();
        send(asha, "/api/top-ups", key, "{\"amountPaise\":100}").andExpect(status().isCreated());
        send(ravi, "/api/top-ups", key, "{\"amountPaise\":100}").andExpect(status().isCreated());
    }

    @Test
    void parallelRetriesPayOnce() throws Exception {
        topUp(asha, 1000);
        String key = newKey();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        Set<String> paymentIds = new HashSet<>();
        try {
            List<Future<MockHttpServletResponse>> results = IntStream.range(0, 8).mapToObj(i -> pool.submit(() -> {
                start.await();
                return transfer(asha, ravi, 100, key).andReturn().getResponse();
            })).toList();
            start.countDown();
            for (Future<MockHttpServletResponse> result : results) {
                assertThat(result.get().getStatus()).isIn(200, 201);
                paymentIds.add(id(result.get().getContentAsString()));
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(paymentIds).hasSize(1);
        assertBalance(asha, 900);
    }

    @Test
    void failedPaymentCanBeRetriedWithItsKey() throws Exception {
        String key = newKey();
        transfer(asha, ravi, 100, key).andExpect(status().isUnprocessableEntity());
        topUp(asha, 100);
        transfer(asha, ravi, 100, key).andExpect(status().isCreated());
    }

    @Test
    void badRequestsAreExplained() throws Exception {
        mvc.perform(post("/api/top-ups").header("Authorization", bearer(asha))
                .contentType(MediaType.APPLICATION_JSON).content("{\"amountPaise\":100}")).andExpect(status().isBadRequest());
        send(asha, "/api/top-ups", "bad key!", "{\"amountPaise\":100}").andExpect(status().isBadRequest());
        send(asha, "/api/top-ups", newKey(), "{\"amountPaise\":0}").andExpect(status().isBadRequest());
        send(asha, "/api/top-ups", newKey(), "{\"amountPaise\":10000001}").andExpect(status().isBadRequest());
        send(asha, "/api/transfers", newKey(), "{\"toEmail\":\"nobody@example.com\",\"amountPaise\":100}").andExpect(status().isNotFound());
        transfer(asha, asha, 100, newKey()).andExpect(status().isBadRequest());
    }

    @Test
    void historyIsPagedAndShowsOnlyMyPayments() throws Exception {
        topUp(asha, 1000);
        for (int i = 1; i <= 4; i++) transfer(asha, ravi, i, newKey());
        String first = read(asha, "/api/payments?limit=3").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].amountPaise").value(4))
                .andExpect(jsonPath("$.items[0].otherParty").value("Ravi"))
                .andExpect(jsonPath("$.items[0].direction").value("DEBIT"))
                .andReturn().getResponse().getContentAsString();
        Object cursor = JsonPath.read(first, "$.nextCursor");
        read(asha, "/api/payments?limit=3&before=" + cursor).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].type").value("TOP_UP")).andExpect(jsonPath("$.nextCursor").isEmpty());
        read(ravi, "/api/payments").andExpect(jsonPath("$.items.length()").value(4));
        read(newUser("Third"), "/api/payments").andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void adminRefundsOnceAndUsersCannot() throws Exception {
        topUp(asha, 1000);
        String payment = id(transfer(asha, ravi, 400, newKey()).andReturn().getResponse().getContentAsString());
        String url = "/api/admin/payments/" + payment + "/refund";
        mvc.perform(post(url).header("Authorization", bearer(asha))).andExpect(status().isForbidden());

        String admin = bearer(newAdmin());
        mvc.perform(post(url).header("Authorization", admin)).andExpect(status().isCreated());
        assertBalance(asha, 1000);
        assertBalance(ravi, 0);
        mvc.perform(post(url).header("Authorization", admin)).andExpect(status().isConflict());
        read(asha, "/api/payments").andExpect(jsonPath("$.items[1].refunded").value(true));
    }

    @Test
    void refundFailsIfReceiverSpentTheMoney() throws Exception {
        topUp(asha, 500);
        String payment = id(transfer(asha, ravi, 500, newKey()).andReturn().getResponse().getContentAsString());
        transfer(ravi, newUser("Third"), 1, newKey()).andExpect(status().isCreated());
        mvc.perform(post("/api/admin/payments/" + payment + "/refund").header("Authorization", bearer(newAdmin())))
                .andExpect(status().isUnprocessableEntity());
        assertBalance(ravi, 499);
    }

    @Test
    void paymentCreatesNotifications() throws Exception {
        topUp(asha, 1000);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> read(asha, "/api/notifications")
                .andExpect(jsonPath("$[0].message").value("₹10.00 was added to your wallet")));
    }

    private void topUp(User user, long paise) throws Exception {
        send(user, "/api/top-ups", newKey(), "{\"amountPaise\":%d}".formatted(paise)).andExpect(status().isCreated());
    }

    private ResultActions transfer(User from, User to, long paise, String key) throws Exception {
        return send(from, "/api/transfers", key, "{\"toEmail\":\"%s\",\"amountPaise\":%d}".formatted(to.getEmail(), paise));
    }

    private ResultActions send(User user, String url, String key, String json) throws Exception {
        return mvc.perform(post(url).header("Authorization", bearer(user)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions read(User user, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", bearer(user)));
    }

    private void assertBalance(User user, long paise) throws Exception {
        read(user, "/api/wallet").andExpect(jsonPath("$.balancePaise").value(paise));
    }

    private User newUser(String name) {
        return auth.register(UUID.randomUUID() + "@example.com", "test-pass-123", name);
    }

    private User newAdmin() {
        User admin = newUser("Admin");
        db.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", admin.getId());
        return auth.findByEmail(admin.getEmail()).orElseThrow();
    }

    private String bearer(User user) {
        return "Bearer " + tokens.issueFor(user).value();
    }

    private static String id(String json) {
        return JsonPath.read(json, "$.paymentId");
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }
}
