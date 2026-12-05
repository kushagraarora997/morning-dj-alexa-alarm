package com.morningdj.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SlateDateResolverTest {

    @Test
    void resolvesEarlyMorningIstDateInsteadOfPreviousUtcDay() {
        // 2026-12-04 20:30 UTC == 2026-12-05 02:00 IST (Saturday morning in India)
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-04T20:30:00Z"), ZoneOffset.UTC);
        SlateDateResolver istResolver = new SlateDateResolver(fixedClock);

        assertEquals(LocalDate.of(2026, 12, 5), istResolver.today());
        assertEquals(MorningMood.WEEKEND_CHILL, istResolver.moodForToday());
    }

    @ParameterizedTest
    @CsvSource({
            "2026-11-30, WEEKDAY_UPBEAT", // Monday
            "2026-12-01, WEEKDAY_UPBEAT", // Tuesday
            "2026-12-02, WEEKDAY_UPBEAT", // Wednesday
            "2026-12-03, WEEKDAY_UPBEAT", // Thursday
            "2026-12-04, WEEKDAY_UPBEAT", // Friday
            "2026-12-05, WEEKEND_CHILL",  // Saturday
            "2026-12-06, WEEKEND_CHILL"   // Sunday
    })
    void mapsDaysOfWeekToExpectedMorningMood(LocalDate date, MorningMood expectedMood) {
        assertEquals(expectedMood, SlateDateResolver.moodFor(date));
    }
}
