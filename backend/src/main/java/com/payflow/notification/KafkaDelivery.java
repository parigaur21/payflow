package com.payflow.notification;

import com.payflow.outbox.EventPublisher;
import com.payflow.outbox.PaymentEvent;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.databind.json.JsonMapper;

/** Outbox to Kafka to notifications. Turned on with KAFKA_ENABLED=true. */
@Configuration
@ConditionalOnProperty(name = "payflow.kafka.enabled", havingValue = "true")
class KafkaDelivery {

    static final String TOPIC = "payflow.payments";
    static final String DEAD_LETTERS = TOPIC + ".dead";

    @Bean
    NewTopic paymentsTopic() {
        return TopicBuilder.name(TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic deadLettersTopic() {
        return TopicBuilder.name(DEAD_LETTERS).partitions(1).replicas(1).build();
    }

    /** The result completes when Kafka confirms, so the outbox marks an event sent only when it really is. */
    @Bean
    EventPublisher kafkaPublisher(KafkaTemplate<String, String> kafka, JsonMapper json) {
        return event -> kafka.send(TOPIC, event.paymentId().toString(), json.writeValueAsString(event));
    }

    /** Tries a message 3 times in total, then moves it to the dead-letter topic. */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka) {
        DeadLetterPublishingRecoverer toDeadLetters = new DeadLetterPublishingRecoverer(kafka,
                (message, error) -> new TopicPartition(DEAD_LETTERS, 0));
        return new DefaultErrorHandler(toDeadLetters, new FixedBackOff(500, 2));
    }

    @Bean
    Listener paymentListener(Notifications notifications, JsonMapper json) {
        return new Listener(notifications, json);
    }

    static class Listener {
        private final Notifications notifications;
        private final JsonMapper json;

        Listener(Notifications notifications, JsonMapper json) {
            this.notifications = notifications;
            this.json = json;
        }

        @KafkaListener(topics = TOPIC)
        void onPayment(String message) {
            notifications.createFor(json.readValue(message, PaymentEvent.class));
        }
    }
}
