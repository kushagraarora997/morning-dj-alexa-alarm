package com.morningdj.core.discovery;

import com.morningdj.core.http.RetryPolicy.Sleeper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Simple minimum-interval rate limiter using injected {@link Clock} and {@link Sleeper}
 * to respect strict public API rate limits (e.g., MusicBrainz {@code <= 1 req/sec}).
 */
public final class RateLimiter {

    private final Duration minInterval;
    private final Clock clock;
    private final Sleeper sleeper;
    private Instant nextAllowedAt;

    /**
     * Creates a rate limiter enforcing {@code minInterval} between consecutive {@link #acquire()} calls.
     */
    public RateLimiter(Duration minInterval, Clock clock, Sleeper sleeper) {
        Objects.requireNonNull(minInterval, "minInterval must not be null");
        if (minInterval.isNegative()) {
            throw new IllegalArgumentException("minInterval must not be negative");
        }
        this.minInterval = minInterval;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper must not be null");
    }

    /**
     * Creates a production limiter backed by UTC clock and {@link Thread#sleep(long)}.
     */
    public static RateLimiter ofInterval(Duration minInterval) {
        return new RateLimiter(minInterval, Clock.systemUTC(), d -> Thread.sleep(d.toMillis()));
    }

    /**
     * Blocks only if the minimum spacing since the prior request has not elapsed yet.
     */
    public synchronized void acquire() throws InterruptedException {
        if (minInterval.isZero()) {
            return;
        }
        Instant now = clock.instant();
        if (nextAllowedAt != null && now.isBefore(nextAllowedAt)) {
            sleeper.sleep(Duration.between(now, nextAllowedAt));
            now = clock.instant();
        }
        nextAllowedAt = now.plus(minInterval);
    }
}
