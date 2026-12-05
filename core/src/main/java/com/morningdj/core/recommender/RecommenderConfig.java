package com.morningdj.core.recommender;

import java.time.Duration;
import java.util.Objects;

/**
 * Tuning parameters for nightly {@link RecommenderEngine} wake-up scoring and cooldown filtering.
 */
public record RecommenderConfig(
        Duration cooldownWindow,
        int discoveryLimit,
        int maxVerifiedFinalists
) {
    /**
     * Default 30-day cooldown window preventing recently played/skipped tracks from repeating.
     */
    public static final Duration DEFAULT_COOLDOWN = Duration.ofDays(30);

    /**
     * Validates positive durations and bounds.
     */
    public RecommenderConfig {
        Objects.requireNonNull(cooldownWindow, "cooldownWindow must not be null");
        if (cooldownWindow.isNegative()) {
            throw new IllegalArgumentException("cooldownWindow must not be negative");
        }
        if (discoveryLimit < 3) {
            throw new IllegalArgumentException("discoveryLimit must be >= 3");
        }
        if (maxVerifiedFinalists < 3) {
            throw new IllegalArgumentException("maxVerifiedFinalists must be >= 3");
        }
    }

    /**
     * Returns balanced production defaults (30-day cooldown, 30 discovery candidates, 12 verified finalists).
     */
    public static RecommenderConfig defaults() {
        return new RecommenderConfig(DEFAULT_COOLDOWN, 30, 12);
    }
}
