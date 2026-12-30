package com.payflow.outbox;

import java.util.concurrent.CompletableFuture;

/** The result must fail if the event was not delivered, so that the outbox tries again. */
public interface EventPublisher {
    CompletableFuture<?> publish(PaymentEvent event);
}
