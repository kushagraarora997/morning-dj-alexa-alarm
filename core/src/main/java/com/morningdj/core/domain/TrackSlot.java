package com.morningdj.core.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Ordered track slots inside a daily recommendation slate.
 *
 * <ul>
 *   <li>{@link #PRIMARY}: Pick #1 tailored to today's mood.</li>
 *   <li>{@link #BACKUP_2}: Different-vibe fallback played on "Next" / "Change the song".</li>
 *   <li>{@link #BACKUP_3}: High-confidence comfort fallback for repeated skips or playback errors.</li>
 * </ul>
 */
public enum TrackSlot {
    PRIMARY,
    BACKUP_2,
    BACKUP_3;

    /**
     * Returns the next fallback slot after this slot, or empty if fallbacks are exhausted.
     */
    public Optional<TrackSlot> next() {
        return switch (this) {
            case PRIMARY -> Optional.of(BACKUP_2);
            case BACKUP_2 -> Optional.of(BACKUP_3);
            case BACKUP_3 -> Optional.empty();
        };
    }

    /**
     * Parses a slot name case-insensitively without throwing on unknown or null input.
     */
    public static Optional<TrackSlot> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (TrackSlot slot : values()) {
            if (slot.name().equals(normalized)) {
                return Optional.of(slot);
            }
        }
        return Optional.empty();
    }
}
