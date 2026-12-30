package com.payflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.payflow.PostgresTestConfig;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AuthFlowTest {

    static final String PASSWORD = "correct-horse-1";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired JwtEncoder encoder;

    final String email = UUID.randomUUID() + "@example.com";

    @Test
    void registrationCreatesUserWithEmptyWallet() throws Exception {
        String body = register(email, PASSWORD).andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(content().string(not(containsString("assword"))))
                .andReturn().getResponse().getContentAsString();

        wallet(JsonPath.read(body, "$.accessToken")).andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.balancePaise").value(0));
    }

    @Test
    void passwordIsStoredAsBcryptHash() throws Exception {
        register(email, PASSWORD).andExpect(status().isCreated());
        assertThat(db.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email))
                .startsWith("$2").doesNotContain(PASSWORD);
    }

    @Test
    void loginIgnoresEmailCaseAndReturnsWorkingToken() throws Exception {
        register(email, PASSWORD);
        String body = login(email.toUpperCase(), PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        wallet(JsonPath.read(body, "$.accessToken")).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndUnknownEmailLookTheSame() throws Exception {
        register(email, PASSWORD);
        String wrong = login(email, "wrong-password").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknown = login("nobody-" + email, PASSWORD).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        assertThat(wrong).isEqualTo(unknown).contains("Wrong email or password");
    }

    @Test
    void duplicateEmailIsRejectedWhateverTheCase() throws Exception {
        register(email, PASSWORD).andExpect(status().isCreated());
        register(email.toUpperCase(), PASSWORD).andExpect(status().isConflict());
    }

    @Test
    void simultaneousRegistrationsCreateOneUserAndOneWallet() throws Exception {
        int requests = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        try {
            Callable<Integer> attempt = () -> {
                start.await();
                return register(email, PASSWORD).andReturn().getResponse().getStatus();
            };
            List<Future<Integer>> results = IntStream.range(0, requests).mapToObj(i -> pool.submit(attempt)).toList();
            start.countDown();
            int created = 0;
            for (Future<Integer> result : results) {
                int status = result.get();
                assertThat(status).isIn(201, 409);
                if (status == 201) created++;
            }
            assertThat(created).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(db.queryForObject("SELECT count(*) FROM accounts a JOIN users u ON u.id = a.user_id WHERE u.email = ?",
                Integer.class, email)).isEqualTo(1);
    }

    @Test
    void invalidFieldsAreExplained() throws Exception {
        register("not-an-email", "short").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").value("must be at least 8 characters"));
    }

    @Test
    void passwordOver72BytesIsRejected() throws Exception {
        register(email, "é".repeat(37)).andExpect(status().isBadRequest()); // 37 characters, 74 bytes
    }

    @Test
    void tamperedExpiredAndForeignTokensAreRejected() throws Exception {
        String body = register(email, PASSWORD).andReturn().getResponse().getContentAsString();
        String userId = JsonPath.read(body, "$.userId");
        String[] parts = JsonPath.<String>read(body, "$.accessToken").split("\\.");
        String otherSignature = token("payflow", UUID.randomUUID().toString(), Instant.now().plusSeconds(60)).split("\\.")[2];

        wallet(parts[0] + "." + parts[1] + "." + otherSignature).andExpect(status().isUnauthorized());
        wallet(token("payflow", userId, Instant.now().minusSeconds(120))).andExpect(status().isUnauthorized());
        wallet(token("someone-else", userId, Instant.now().plusSeconds(60))).andExpect(status().isUnauthorized());
        wallet(token("payflow", userId, Instant.now().plusSeconds(60))).andExpect(status().isOk()); // control
    }

    @Test
    void normalUserCannotReachAdminUrls() throws Exception {
        String body = register(email, PASSWORD).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.accessToken");
        mvc.perform(get("/api/admin/payments").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
    }

    private ResultActions register(String email, String password) throws Exception {
        return send("/api/auth/register",
                "{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"Test User\"}".formatted(email, password));
    }

    private ResultActions login(String email, String password) throws Exception {
        return send("/api/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    private ResultActions send(String url, String json) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions wallet(String token) throws Exception {
        return mvc.perform(get("/api/wallet").header("Authorization", "Bearer " + token));
    }

    private String token(String issuer, String userId, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).subject(userId).claim("role", "USER")
                .issuedAt(expiresAt.minusSeconds(600)).expiresAt(expiresAt).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
