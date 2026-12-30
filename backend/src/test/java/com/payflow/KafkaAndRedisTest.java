package com.payflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.payflow.auth.AuthService;
import com.payflow.notification.Notifications;
import com.payflow.payment.TransferService;
import com.payflow.ratelimit.RateLimiter;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;

/** The full setup: outbox to Kafka to notifications, and rate limits shared through Redis. */
@SpringBootTest(properties = {"payflow.kafka.enabled=true", "payflow.rate-limit.redis=true"})
@Import({PostgresTestConfig.class, KafkaAndRedisTest.Containers.class})
class KafkaAndRedisTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean
        @ServiceConnection
        KafkaContainer kafka() {
            // The start script is sometimes still being copied when the container runs it (exit code 126).
            return new KafkaContainer("apache/kafka-native:4.1.0").withStartupAttempts(3);
        }

        @Bean
        @ServiceConnection(name = "redis")
        GenericContainer<?> redis() {
            return new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);
        }
    }

    @Autowired TransferService transfers;
    @Autowired AuthService auth;
    @Autowired Notifications notifications;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired KafkaContainer kafkaContainer;
    @Autowired RateLimiter limiter;
    @Autowired StringRedisTemplate redis;

    @Test
    void paymentReachesBothUsersThroughKafka() {
        UUID asha = newUser("Asha");
        UUID ravi = newUser("Ravi");
        transfers.topUp(asha, 1000);
        transfers.transfer(asha, ravi, 250, null);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(notifications.latestFor(asha)).extracting(Notifications.Item::message)
                    .containsExactlyInAnyOrder("₹10.00 was added to your wallet", "You sent ₹2.50 to Ravi");
            assertThat(notifications.latestFor(ravi)).extracting(Notifications.Item::message)
                    .containsExactly("You received ₹2.50 from Asha");
        });
    }

    @Test
    void unreadableMessageGoesToDeadLetters() {
        String broken = "not json " + UUID.randomUUID();
        kafka.send("payflow.payments", broken);
        try (var consumer = new KafkaConsumer<>(Map.of("bootstrap.servers", kafkaContainer.getBootstrapServers(),
                "group.id", "test", "auto.offset.reset", "earliest"), new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("payflow.payments.dead"));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                for (var record : consumer.poll(Duration.ofMillis(500))) {
                    if (broken.equals(record.value())) return true;
                }
                return false;
            });
        }
    }

    @Test
    void limitIsCountedInRedis() {
        String key = "test-" + UUID.randomUUID();
        assertThat(limiter.allow(key, 1)).isTrue();
        assertThat(redis.keys("rate:" + key + ":*")).hasSize(1)
                .allSatisfy(k -> assertThat(redis.getExpire(k)).as("counter expires").isPositive());
        limiter.allow(key, 1);
        limiter.allow(key, 1);
        assertThat(limiter.allow(key, 1)).isFalse();
    }

    private UUID newUser(String name) {
        return auth.register(UUID.randomUUID() + "@example.com", "test-pass-123", name).getId();
    }
}
