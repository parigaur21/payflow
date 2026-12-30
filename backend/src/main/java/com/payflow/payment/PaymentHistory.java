package com.payflow.payment;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only lists, written in SQL because they join several tables. */
@Repository
class PaymentHistory {

    record Item(long cursor, UUID paymentId, String type, String direction, long amountPaise, long balanceAfterPaise,
            String otherParty, String note, boolean refunded, Instant createdAt) {}

    record AdminItem(UUID paymentId, String type, long amountPaise, String fromEmail, String toEmail, String note,
            boolean refunded, Instant createdAt) {}

    private final JdbcTemplate db;

    PaymentHistory(JdbcTemplate db) {
        this.db = db;
    }

    /** Pages by ledger id, not OFFSET, so late pages stay fast and new payments do not shift them. */
    List<Item> ofUser(UUID userId, long before, int limit) {
        return db.query("""
                SELECT l.id, p.id AS payment_id, p.type, l.direction, l.amount_paise, l.balance_after_paise, p.note, p.created_at,
                       other_user.full_name AS other_party,
                       EXISTS (SELECT 1 FROM payments r WHERE r.refund_of = p.id AND r.status <> 'FAILED') AS refunded
                FROM accounts me
                JOIN ledger_entries l ON l.account_id = me.id
                JOIN payments p ON p.id = l.payment_id
                JOIN accounts other ON other.id = CASE WHEN p.from_account_id = me.id THEN p.to_account_id ELSE p.from_account_id END
                LEFT JOIN users other_user ON other_user.id = other.user_id
                WHERE me.user_id = ? AND l.id < ?
                ORDER BY l.id DESC LIMIT ?""",
                (rs, row) -> new Item(rs.getLong("id"), rs.getObject("payment_id", UUID.class), rs.getString("type"),
                        rs.getString("direction"), rs.getLong("amount_paise"), rs.getLong("balance_after_paise"),
                        rs.getString("other_party"), rs.getString("note"), rs.getBoolean("refunded"), createdAt(rs)),
                userId, before, limit);
    }

    List<AdminItem> latest(int limit) {
        return db.query("""
                SELECT p.id, p.type, p.amount_paise, p.note, p.created_at, fu.email AS from_email, tu.email AS to_email,
                       EXISTS (SELECT 1 FROM payments r WHERE r.refund_of = p.id AND r.status <> 'FAILED') AS refunded
                FROM payments p
                JOIN accounts f ON f.id = p.from_account_id LEFT JOIN users fu ON fu.id = f.user_id
                JOIN accounts t ON t.id = p.to_account_id LEFT JOIN users tu ON tu.id = t.user_id
                ORDER BY p.created_at DESC LIMIT ?""",
                (rs, row) -> new AdminItem(rs.getObject("id", UUID.class), rs.getString("type"), rs.getLong("amount_paise"),
                        rs.getString("from_email"), rs.getString("to_email"), rs.getString("note"), rs.getBoolean("refunded"), createdAt(rs)),
                limit);
    }

    private static Instant createdAt(ResultSet rs) throws SQLException {
        return rs.getTimestamp("created_at").toInstant();
    }
}
