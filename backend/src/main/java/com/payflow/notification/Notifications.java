package com.payflow.notification;

import com.payflow.outbox.PaymentEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Notifications {

    public record Item(long id, String message, Instant createdAt) {}

    private final JdbcTemplate db;

    Notifications(JdbcTemplate db) {
        this.db = db;
    }

    /** Safe to call twice with the same event. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createFor(PaymentEvent event) {
        String amount = rupees(event.amountPaise());
        switch (event.type()) {
            case "TOP_UP" -> save(event.toUserId(), event, amount + " was added to your wallet");
            case "TRANSFER" -> {
                save(event.fromUserId(), event, "You sent " + amount + " to " + name(event.toUserId()));
                save(event.toUserId(), event, "You received " + amount + " from " + name(event.fromUserId()));
            }
            case "REFUND" -> {
                save(event.fromUserId(), event, amount + " was returned to " + name(event.toUserId()));
                save(event.toUserId(), event, "You got a refund of " + amount + " from " + name(event.fromUserId()));
            }
            default -> throw new IllegalArgumentException("Unknown event type " + event.type());
        }
    }

    public List<Item> latestFor(UUID userId) {
        return db.query("SELECT id, message, created_at FROM notifications WHERE user_id = ? ORDER BY id DESC LIMIT 20",
                (rs, row) -> new Item(rs.getLong("id"), rs.getString("message"), rs.getTimestamp("created_at").toInstant()), userId);
    }

    private void save(UUID userId, PaymentEvent event, String message) {
        db.update("INSERT INTO notifications (user_id, payment_id, message) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                userId, event.paymentId(), message);
    }

    /** 12345678 becomes ₹1,23,456.78. Java's own number formats cannot group digits the Indian way. */
    static String rupees(long paise) {
        String whole = Long.toString(paise / 100).replaceAll("(?<=\\d)(?=(\\d{2})*\\d{3}$)", ",");
        return "₹%s.%02d".formatted(whole, paise % 100);
    }

    private String name(UUID userId) {
        return db.queryForObject("SELECT full_name FROM users WHERE id = ?", String.class, userId);
    }
}
