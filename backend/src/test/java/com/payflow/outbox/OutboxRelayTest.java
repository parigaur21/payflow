package com.payflow.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.payflow.PostgresTestConfig;
import com.payflow.auth.AuthService;
import com.payflow.payment.TransferService;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = "payflow.outbox.poll-delay=1h") // the test decides when to deliver
@Import(PostgresTestConfig.class)
class OutboxRelayTest {

    @Autowired OutboxRelay relay;
    @Autowired TransferService transfers;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate db;
    @MockitoBean EventPublisher publisher;

    @Test
    void failedEventIsRetriedAndThenDelivered() {
        doReturn(CompletableFuture.failedFuture(new IllegalStateException("down"))).when(publisher).publish(argThat(e -> true));
        UUID payment = topUp();
        relay.deliverWaiting();
        assertThat(count(payment, "sent_at IS NULL AND attempts = 1 AND last_error LIKE '%down%'")).isEqualTo(1);

        doReturn(CompletableFuture.completedFuture(null)).when(publisher).publish(argThat(e -> true));
        relay.deliverWaiting();
        assertThat(count(payment, "sent_at IS NULL")).as("waits before the next try").isEqualTo(1);

        makeDue(payment);
        relay.deliverWaiting();
        assertThat(count(payment, "sent_at IS NOT NULL AND attempts = 2")).isEqualTo(1);
        relay.deliverWaiting();
        verify(publisher, times(2)).publish(argThat(e -> e.paymentId().equals(payment)));
    }

    @Test
    void eventIsSetAsideAfterFiveFailures() {
        doThrow(new IllegalStateException("bad event")).when(publisher).publish(argThat(e -> true));
        UUID payment = topUp();
        for (int i = 0; i < 7; i++) {
            makeDue(payment);
            relay.deliverWaiting();
        }
        assertThat(count(payment, "dead_at IS NOT NULL AND attempts = 5")).isEqualTo(1);
        verify(publisher, atLeastOnce()).publish(argThat(e -> e.paymentId().equals(payment)));
    }

    @Test
    void oneBadEventDoesNotBlockTheOthers() {
        UUID good = topUp();
        UUID bad = topUp();
        UUID alsoGood = topUp();
        doReturn(CompletableFuture.completedFuture(null)).when(publisher).publish(argThat(e -> true));
        doThrow(new IllegalStateException("bad event")).when(publisher).publish(argThat(e -> e != null && e.paymentId().equals(bad)));
        relay.deliverWaiting();
        assertThat(count(good, "sent_at IS NOT NULL")).isEqualTo(1);
        assertThat(count(bad, "sent_at IS NULL AND attempts = 1")).isEqualTo(1);
        assertThat(count(alsoGood, "sent_at IS NOT NULL")).isEqualTo(1);
    }

    private UUID topUp() {
        return transfers.topUp(auth.register(UUID.randomUUID() + "@example.com", "test-pass-123", "Test").getId(), 100).getId();
    }

    private void makeDue(UUID payment) {
        db.update("UPDATE outbox_events SET next_attempt_at = now() WHERE payment_id = ?", payment);
    }

    private int count(UUID payment, String where) {
        return db.queryForObject("SELECT count(*) FROM outbox_events WHERE payment_id = ? AND " + where, Integer.class, payment);
    }
}
