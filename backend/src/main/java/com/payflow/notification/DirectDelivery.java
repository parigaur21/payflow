package com.payflow.notification;

import com.payflow.outbox.EventPublisher;
import com.payflow.outbox.PaymentEvent;
import java.util.concurrent.CompletableFuture;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Used when Kafka is off, for example on small free hosting. */
@Component
@ConditionalOnProperty(name = "payflow.kafka.enabled", havingValue = "false", matchIfMissing = true)
class DirectDelivery implements EventPublisher {

    private final Notifications notifications;

    DirectDelivery(Notifications notifications) {
        this.notifications = notifications;
    }

    @Override
    public CompletableFuture<?> publish(PaymentEvent event) {
        notifications.createFor(event);
        return CompletableFuture.completedFuture(null);
    }
}
