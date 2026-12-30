package com.payflow.payment;

import com.payflow.common.ConflictException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes a retried request return the first payment instead of making a new one. The key and the
 * payment are saved in one transaction. If the payment fails, the key is rolled back too, so the
 * client can try again with it.
 */
@Component
class IdempotencyKeys {

    record Result(Payment payment, boolean replayed) {}

    private final JdbcTemplate db;
    private final PaymentRepository payments;

    IdempotencyKeys(JdbcTemplate db, PaymentRepository payments) {
        this.db = db;
        this.payments = payments;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Result once(UUID userId, String key, String request, Supplier<Payment> action) {
        String hash = sha256(request);
        // If another request holds this key, PostgreSQL waits here until it commits or rolls back.
        int inserted = db.update("""
                INSERT INTO idempotency_keys (user_id, idempotency_key, request_hash) VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING""", userId, key, hash);
        if (inserted == 0) {
            Map<String, Object> saved = db.queryForMap(
                    "SELECT request_hash, payment_id FROM idempotency_keys WHERE user_id = ? AND idempotency_key = ?", userId, key);
            if (!hash.equals(saved.get("request_hash"))) {
                throw new ConflictException("This Idempotency-Key was already used for a different request");
            }
            return new Result(payments.findById((UUID) saved.get("payment_id")).orElseThrow(), true);
        }
        Payment payment = action.get();
        db.update("UPDATE idempotency_keys SET payment_id = ? WHERE user_id = ? AND idempotency_key = ?", payment.getId(), userId, key);
        return new Result(payment, false);
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
