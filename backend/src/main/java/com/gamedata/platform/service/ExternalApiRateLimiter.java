package com.gamedata.platform.service;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class ExternalApiRateLimiter {

    private final Clock clock;
    private final Map<String, Long> nextAllowedAtByKey = new HashMap<>();

    public ExternalApiRateLimiter() {
        this(Clock.systemUTC());
    }

    ExternalApiRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public void throttle(String key, Duration minInterval) {
        long delayMillis = reserveDelayMillis(key, minInterval);
        if (delayMillis <= 0) {
            return;
        }

        try {
            Thread.sleep(delayMillis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for external API rate limit", exception);
        }
    }

    synchronized long reserveDelayMillis(String key, Duration minInterval) {
        if (key == null || key.isBlank() || minInterval == null || minInterval.isZero() || minInterval.isNegative()) {
            return 0;
        }

        long intervalMillis = minInterval.toMillis();
        if (intervalMillis <= 0) {
            return 0;
        }

        long now = clock.millis();
        long nextAllowedAt = nextAllowedAtByKey.getOrDefault(key, now);
        long delayMillis = Math.max(0, nextAllowedAt - now);
        nextAllowedAtByKey.put(key, now + delayMillis + intervalMillis);
        return delayMillis;
    }
}
