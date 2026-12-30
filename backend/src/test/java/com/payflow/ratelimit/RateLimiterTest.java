package com.payflow.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class RateLimiterTest {

    final AtomicLong now = new AtomicLong(60_000);
    final Clock clock = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId zone) { return this; }
        public Instant instant() { return Instant.ofEpochMilli(now.get()); }
    };

    @Test
    void blocksAfterTheLimitAndResetsNextMinute() {
        RateLimiter limiter = new MemoryRateLimiter(clock);
        assertThat(limiter.allow("a", 2)).isTrue();
        assertThat(limiter.allow("a", 2)).isTrue();
        assertThat(limiter.allow("a", 2)).isFalse();
        assertThat(limiter.allow("b", 2)).as("other callers are not affected").isTrue();
        now.addAndGet(60_000);
        assertThat(limiter.allow("a", 2)).isTrue();
    }

    @Test
    void keepsLimitingWhenRedisIsDown() {
        StringRedisTemplate redis = mock();
        when(redis.execute(any(RedisScript.class), any())).thenThrow(new RedisConnectionFailureException("down"));
        RateLimiter limiter = new RedisRateLimiter(redis, new MemoryRateLimiter(clock), clock);
        assertThat(limiter.allow("a", 1)).isTrue();
        assertThat(limiter.allow("a", 1)).isFalse();
    }
}
