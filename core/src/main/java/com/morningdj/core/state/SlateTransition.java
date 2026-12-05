package com.morningdj.core.state;

import com.morningdj.core.domain.DailySlate;

import java.util.Objects;

/**
 * Result of applying an Alexa lifecycle/voice event to a {@link DailySlate}.
 *
 * @param updatedSlate updated immutable slate to persist, or {@code null} when no slate existed
 * @param decision     Alexa playback decision to execute
 * @param alreadySaved true when a save request hit an already-saved slot (idempotent no-op guard)
 */
public record SlateTransition(
        DailySlate updatedSlate,
        PlaybackDecision decision,
        boolean alreadySaved
) {
    /**
     * Validates non-null playback decision.
     */
    public SlateTransition {
        Objects.requireNonNull(decision, "decision must not be null");
    }

    /**
     * Factory for transitions that are not duplicate save attempts.
     */
    public static SlateTransition of(DailySlate updatedSlate, PlaybackDecision decision) {
        return new SlateTransition(updatedSlate, decision, false);
    }
}
