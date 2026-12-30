package com.payflow.ratelimit;

import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Shares one count between all app instances. Falls back to a local count if Redis is down. */
class RedisRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    /** One script, so a crash cannot leave a counter that never expires. */
    private static final RedisScript<Long> COUNT = RedisScript.of("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('EXPIRE', KEYS[1], 120) end
            return n""", Long.class);

    private final StringRedisTemplate redis;
    private final RateLimiter fallback;
    private final Clock clock;

    RedisRateLimiter(StringRedisTemplate redis, RateLimiter fallback, Clock clock) {
        this.redis = redis;
        this.fallback = fallback;
        this.clock = clock;
    }

    @Override
    public boolean allow(String key, int perMinute) {
        try {
            Long count = redis.execute(COUNT, List.of("rate:" + key + ":" + clock.millis() / 60_000));
            return count <= perMinute;
        } catch (DataAccessException e) {
            log.warn("Redis is not available, counting locally: {}", e.getMessage());
            return fallback.allow(key, perMinute);
        }
    }
}
