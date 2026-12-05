package com.morningdj.core.domain;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;

/**
 * Structured Alexa AudioPlayer token encoded as {@code yyyy-MM-dd|SLOT|loopCount}.
 */
public record PlaybackToken(
        LocalDate date,
        TrackSlot slot,
        int loopCount
) {
    private static final String DELIMITER = "|";

    /**
     * Validates non-null fields and positive loop count (1-based).
     */
    public PlaybackToken {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(slot, "slot must not be null");
        if (loopCount < 1) {
            throw new IllegalArgumentException("loopCount must be >= 1, got " + loopCount);
        }
    }

    /**
     * Creates loop #1 token for a slot.
     */
    public static PlaybackToken initial(LocalDate date, TrackSlot slot) {
        return new PlaybackToken(date, slot, 1);
    }

    /**
     * Encodes the token for Alexa {@code AudioItem.Stream.token}.
     */
    public String encode() {
        return date + DELIMITER + slot.name() + DELIMITER + loopCount;
    }

    /**
     * Returns a token for the subsequent 30-second preview loop of the same slot.
     */
    public PlaybackToken nextLoop() {
        return new PlaybackToken(date, slot, loopCount + 1);
    }

    /**
     * Strictly parses a raw token string, returning empty on null or malformed tokens without throwing.
     */
    public static Optional<PlaybackToken> tryParse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String[] parts = raw.trim().split("\\|", -1);
        if (parts.length != 3) {
            return Optional.empty();
        }
        try {
            LocalDate parsedDate = LocalDate.parse(parts[0].trim());
            Optional<TrackSlot> parsedSlot = TrackSlot.parse(parts[1]);
            if (parsedSlot.isEmpty()) {
                return Optional.empty();
            }
            int parsedLoop = Integer.parseInt(parts[2].trim());
            if (parsedLoop < 1) {
                return Optional.empty();
            }
            return Optional.of(new PlaybackToken(parsedDate, parsedSlot.get(), parsedLoop));
        } catch (DateTimeParseException | NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    /**
     * Total non-throwing parser that recovers to loop #1 of {@code fallbackDate} / {@link TrackSlot#PRIMARY}
     * whenever Alexa sends a null, empty, or corrupted token.
     */
    public static PlaybackToken parseOrDefault(String raw, LocalDate fallbackDate) {
        return parseOrDefault(raw, fallbackDate, TrackSlot.PRIMARY);
    }

    /**
     * Total non-throwing parser recovering to loop #1 of the specified fallback date and slot.
     */
    public static PlaybackToken parseOrDefault(String raw, LocalDate fallbackDate, TrackSlot fallbackSlot) {
        Objects.requireNonNull(fallbackDate, "fallbackDate must not be null");
        Objects.requireNonNull(fallbackSlot, "fallbackSlot must not be null");
        return tryParse(raw).orElseGet(() -> initial(fallbackDate, fallbackSlot));
    }
}
