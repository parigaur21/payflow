package com.payflow.ratelimit;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;

/** Counts inside one app instance. */
class MemoryRateLimiter implements RateLimiter {

    private record Window(long minute, int count) {}

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;
    private volatile long lastCleanup;

    MemoryRateLimiter(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean allow(String key, int perMinute) {
        long minute = clock.millis() / 60_000;
        if (minute != lastCleanup) {
            lastCleanup = minute;
            windows.values().removeIf(w -> w.minute() < minute); // keeps memory from growing
        }
        return windows.compute(key, (k, w) -> w == null || w.minute() != minute ? new Window(minute, 1) : new Window(minute, w.count() + 1))
                .count() <= perMinute;
    }
}
