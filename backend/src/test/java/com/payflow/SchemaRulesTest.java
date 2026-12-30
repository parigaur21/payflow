package com.payflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Proves the database refuses bad money movements even if the Java code has a bug. */
@SpringBootTest
@AutoConfigureMockMvc // same setup as ApplicationTest, so Spring starts only once
@Import(PostgresTestConfig.class)
class SchemaRulesTest {

    static final UUID SYSTEM = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;

    UUID user;
    UUID wallet;

    @BeforeEach
    void createUserWithWallet() {
        user = db.queryForObject("INSERT INTO users (email, password_hash, full_name) VALUES (?, 'x', 'Test') RETURNING id",
                UUID.class, UUID.randomUUID() + "@example.com");
        wallet = db.queryForObject("INSERT INTO accounts (user_id, type) VALUES (?, 'USER') RETURNING id", UUID.class, user);
    }

    @Test
    void acceptsBalancedPayment() {
        UUID payment = post(500, 500);
        assertThat(db.queryForObject("SELECT count(*) FROM ledger_entries WHERE payment_id = ?", Integer.class, payment))
                .isEqualTo(2);
    }

    @Test
    void rejectsUnbalancedPaymentAtCommit() {
        assertThatThrownBy(() -> post(500, 400)).hasStackTraceContaining("is not balanced");
        assertThat(db.queryForObject("SELECT count(*) FROM payments WHERE initiated_by = ?", Integer.class, user)).isZero();
    }

    @Test
    void rejectsNegativeWalletBalance() {
        assertThatThrownBy(() -> db.update("UPDATE accounts SET balance_paise = -1 WHERE id = ?", wallet))
                .hasStackTraceContaining("ck_user_balance_not_negative");
    }

    @Test
    void ledgerCannotBeEditedOrDeleted() {
        UUID payment = post(500, 500);
        assertThatThrownBy(() -> db.update("UPDATE ledger_entries SET amount_paise = 1 WHERE payment_id = ?", payment))
                .hasStackTraceContaining("append-only");
        assertThatThrownBy(() -> db.update("DELETE FROM ledger_entries WHERE payment_id = ?", payment))
                .hasStackTraceContaining("append-only");
    }

    @Test
    void sameIdempotencyKeyCannotBeStoredTwice() {
        String sql = "INSERT INTO idempotency_keys (user_id, idempotency_key, request_hash) VALUES (?, 'key-1', repeat('a', 64))";
        db.update(sql, user);
        assertThatThrownBy(() -> db.update(sql, user)).hasStackTraceContaining("idempotency_keys_pkey");
    }

    @Test
    void paymentCannotBeRefundedTwice() {
        UUID original = post(500, 500);
        String sql = "INSERT INTO payments (type, status, amount_paise, from_account_id, to_account_id, initiated_by, refund_of)"
                + " VALUES ('REFUND', 'COMPLETED', 500, ?, ?, ?, ?)";
        db.update(sql, wallet, SYSTEM, user, original);
        assertThatThrownBy(() -> db.update(sql, wallet, SYSTEM, user, original))
                .hasStackTraceContaining("ux_payment_refunded_once");
    }

    private UUID post(long debit, long credit) {
        return tx.execute(status -> {
            UUID payment = db.queryForObject(
                    "INSERT INTO payments (type, status, amount_paise, from_account_id, to_account_id, initiated_by)"
                            + " VALUES ('TOP_UP', 'COMPLETED', ?, ?, ?, ?) RETURNING id",
                    UUID.class, credit, SYSTEM, wallet, user);
            String entry = "INSERT INTO ledger_entries (payment_id, account_id, direction, amount_paise, balance_after_paise)"
                    + " VALUES (?, ?, ?, ?, ?)";
            db.update(entry, payment, SYSTEM, "DEBIT", debit, -debit);
            db.update(entry, payment, wallet, "CREDIT", credit, credit);
            String balance = "UPDATE accounts SET balance_paise = balance_paise + ? WHERE id = ?";
            db.update(balance, -debit, SYSTEM);
            db.update(balance, credit, wallet);
            return payment;
        });
    }
}
