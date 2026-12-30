package com.payflow.ratelimit;

public interface RateLimiter {
    /** Counts one request and says whether it is within the limit for the current minute. */
    boolean allow(String key, int perMinute);
}
