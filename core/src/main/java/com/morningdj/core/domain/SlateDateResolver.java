package com.morningdj.core.domain;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * {@link Clock}-injected calendar date and morning mood resolver anchored to the configured user timezone
 * (defaulting to {@code Asia/Kolkata} so late-night/early-morning IST hours never skew into UTC dates).
 */
public final class SlateDateResolver {
    /**
     * Default user timezone for Morning DJ playback and daily slate keying.
     */
    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");

    private final Clock clock;
    private final ZoneId zoneId;

    /**
     * Creates a resolver in {@link #DEFAULT_ZONE} using the provided clock.
     */
    public SlateDateResolver(Clock clock) {
        this(clock, DEFAULT_ZONE);
    }

    /**
     * Creates a resolver with explicit clock and target timezone.
     */
    public SlateDateResolver(Clock clock, ZoneId zoneId) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.zoneId = Objects.requireNonNull(zoneId, "zoneId must not be null");
    }

    /**
     * Resolves today's local calendar date in {@link #zoneId}.
     */
    public LocalDate today() {
        Instant now = clock.instant();
        return now.atZone(zoneId).toLocalDate();
    }

    /**
     * Resolves today's {@link MorningMood} in {@link #zoneId}.
     */
    public MorningMood moodForToday() {
        return moodFor(today());
    }

    /**
     * Maps weekdays (Mon-Fri) to {@link MorningMood#WEEKDAY_UPBEAT} and weekends (Sat-Sun)
     * to {@link MorningMood#WEEKEND_CHILL}.
     */
    public static MorningMood moodFor(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        DayOfWeek day = date.getDayOfWeek();
        return (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY)
                ? MorningMood.WEEKEND_CHILL
                : MorningMood.WEEKDAY_UPBEAT;
    }
}
