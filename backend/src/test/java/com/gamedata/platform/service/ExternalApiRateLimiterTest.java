package com.gamedata.platform.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class ExternalApiRateLimiterTest {

    @Test
    void reservesDelayPerEndpointKeyWithoutSleepingInTests() {
        ExternalApiRateLimiter limiter = new ExternalApiRateLimiter(
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        assertThat(limiter.reserveDelayMillis("steam:appdetails", Duration.ofSeconds(1))).isZero();
        assertThat(limiter.reserveDelayMillis("steam:appdetails", Duration.ofSeconds(1))).isEqualTo(1_000);
        assertThat(limiter.reserveDelayMillis("steam:reviews", Duration.ofSeconds(1))).isZero();
    }

    @Test
    void disabledOrBlankLimitsDoNotReserveDelay() {
        ExternalApiRateLimiter limiter = new ExternalApiRateLimiter(
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        assertThat(limiter.reserveDelayMillis("steam:appdetails", Duration.ZERO)).isZero();
        assertThat(limiter.reserveDelayMillis("", Duration.ofSeconds(1))).isZero();
    }
}
