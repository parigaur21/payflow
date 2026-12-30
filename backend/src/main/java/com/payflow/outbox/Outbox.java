package com.payflow.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Saves events in the payment's own transaction. OutboxRelay delivers them afterwards. */
@Component
public class Outbox {

    private final JdbcTemplate db;
    private final JsonMapper json;

    Outbox(JdbcTemplate db, JsonMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void add(PaymentEvent event) {
        db.update("INSERT INTO outbox_events (payment_id, payload) VALUES (?, ?::jsonb)", event.paymentId(), json.writeValueAsString(event));
    }
}
