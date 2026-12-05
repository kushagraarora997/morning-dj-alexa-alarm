package com.morningdj.core.http;

import java.time.Duration;
import java.util.Objects;

/**
 * Bounded exponential-backoff retry configuration for outbound REST calls.
 */
public record RetryPolicy(
        int maxAttempts,
        Duration initialBackoff,
        Duration maxBackoff,
        Sleeper sleeper
) {
    /**
     * Sleep strategy injected to keep retry timing tests deterministic and instant.
     */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    /**
     * Validates positive attempt count and non-negative backoff bounds.
     */
    public RetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1, got " + maxAttempts);
        }
        Objects.requireNonNull(initialBackoff, "initialBackoff must not be null");
        Objects.requireNonNull(maxBackoff, "maxBackoff must not be null");
        Objects.requireNonNull(sleeper, "sleeper must not be null");
        if (initialBackoff.isNegative() || maxBackoff.isNegative()) {
            throw new IllegalArgumentException("backoff durations must not be negative");
        }
        if (maxBackoff.compareTo(initialBackoff) < 0) {
            throw new IllegalArgumentException("maxBackoff must be >= initialBackoff");
        }
    }

    /**
     * Default production retry policy (3 attempts, 250ms -> 2s capped backoff).
     */
    public static RetryPolicy defaultPolicy() {
        return new RetryPolicy(3, Duration.ofMillis(250), Duration.ofSeconds(2), d -> Thread.sleep(d.toMillis()));
    }

    /**
     * Computes capped exponential backoff for a 1-based failed attempt index.
     */
    public Duration backoffForAttempt(int attempt) {
        if (attempt < 1 || initialBackoff.isZero()) {
            return initialBackoff;
        }
        int shift = Math.min(attempt - 1, 10);
        Duration candidate = initialBackoff.multipliedBy(1L << shift);
        return candidate.compareTo(maxBackoff) > 0 ? maxBackoff : candidate;
    }
}
