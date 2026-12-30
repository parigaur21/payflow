package com.payflow.outbox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Delivers saved events at least once. If the app stops after delivering but before marking the
 * event, it is delivered again, so the receiver must ignore repeats.
 */
@Component
public class OutboxRelay {

    static final int MAX_ATTEMPTS = 5;
    static final int BATCH = 100;

    private record Waiting(long id, String payload, int attempts) {}

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final EventPublisher publisher;
    private final JsonMapper json;

    OutboxRelay(JdbcTemplate db, TransactionTemplate tx, EventPublisher publisher, JsonMapper json) {
        this.db = db;
        this.tx = tx;
        this.publisher = publisher;
        this.json = json;
    }

    @Scheduled(initialDelayString = "${payflow.outbox.poll-delay}", fixedDelayString = "${payflow.outbox.poll-delay}")
    public void deliverWaiting() {
        while (tx.execute(status -> deliverBatch()) == BATCH) {
            // a full batch means more may be waiting
        }
    }

    private int deliverBatch() {
        // SKIP LOCKED: several app instances can share the work without delivering the same row together.
        List<Waiting> batch = db.query("""
                SELECT id, payload, attempts FROM outbox_events
                WHERE sent_at IS NULL AND dead_at IS NULL AND next_attempt_at <= now()
                ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED""",
                (rs, row) -> new Waiting(rs.getLong("id"), rs.getString("payload"), rs.getInt("attempts")), BATCH);

        // Start every delivery first, then wait. Waiting after each one is far slower.
        List<CompletableFuture<?>> deliveries = new ArrayList<>();
        for (Waiting event : batch) {
            deliveries.add(start(event));
        }
        List<Object[]> delivered = new ArrayList<>();
        for (int i = 0; i < batch.size(); i++) {
            try {
                deliveries.get(i).get(10, TimeUnit.SECONDS);
                delivered.add(new Object[] {batch.get(i).id()});
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Stopped while delivering events", e); // rolled back, delivered later
            } catch (ExecutionException e) {
                recordFailure(batch.get(i), e.getCause());
            } catch (TimeoutException e) {
                recordFailure(batch.get(i), e);
            }
        }
        db.batchUpdate("UPDATE outbox_events SET sent_at = now(), attempts = attempts + 1 WHERE id = ?", delivered);
        return batch.size();
    }

    private CompletableFuture<?> start(Waiting event) {
        try {
            return publisher.publish(json.readValue(event.payload(), PaymentEvent.class));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /** Waits 2, 4, 8 and 16 seconds between tries, then sets the event aside for a person to look at. */
    private void recordFailure(Waiting event, Throwable e) {
        int attempts = event.attempts() + 1;
        boolean dead = attempts >= MAX_ATTEMPTS;
        String error = String.valueOf(e);
        db.update("""
                UPDATE outbox_events SET attempts = ?, last_error = ?, next_attempt_at = now() + make_interval(secs => ?),
                       dead_at = CASE WHEN ? THEN now() END WHERE id = ?""",
                attempts, error.substring(0, Math.min(500, error.length())), (double) (1 << attempts), dead, event.id());
        log.warn("Event {} failed (try {} of {}): {}", event.id(), attempts, MAX_ATTEMPTS, error);
    }
}
