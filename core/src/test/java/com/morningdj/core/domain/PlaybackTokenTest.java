package com.morningdj.core.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaybackTokenTest {

    private static final LocalDate FALLBACK_DATE = LocalDate.of(2026, 12, 5);

    @Test
    void encodesAndRoundTripsValidToken() {
        PlaybackToken initial = PlaybackToken.initial(FALLBACK_DATE, TrackSlot.BACKUP_2);
        String encoded = initial.encode();

        assertEquals("2026-12-05|BACKUP_2|1", encoded);
        assertEquals(initial, PlaybackToken.tryParse(encoded).orElseThrow());
        assertEquals("2026-12-05|BACKUP_2|2", initial.nextLoop().encode());
    }

    @Test
    void rejectsNonPositiveLoopCountOnConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new PlaybackToken(FALLBACK_DATE, TrackSlot.PRIMARY, 0));
        assertThrows(IllegalArgumentException.class, () -> new PlaybackToken(FALLBACK_DATE, TrackSlot.PRIMARY, -2));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "   ",
            "corrupt-token",
            "2026-12-05|PRIMARY",
            "2026-12-05|PRIMARY|1|extra",
            "not-a-date|PRIMARY|2",
            "2026-12-05|UNKNOWN_SLOT|2",
            "2026-12-05|PRIMARY|notANumber",
            "2026-12-05|PRIMARY|0",
            "2026-12-05|PRIMARY|-5"
    })
    void malformedTokensRecoverGracefullyWithoutThrowing(String rawToken) {
        assertTrue(PlaybackToken.tryParse(rawToken).isEmpty());

        PlaybackToken recovered = PlaybackToken.parseOrDefault(rawToken, FALLBACK_DATE, TrackSlot.BACKUP_3);
        assertEquals(new PlaybackToken(FALLBACK_DATE, TrackSlot.BACKUP_3, 1), recovered);
    }
}
