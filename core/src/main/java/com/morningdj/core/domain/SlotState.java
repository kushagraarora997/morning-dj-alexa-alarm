package com.morningdj.core.domain;

import java.util.Objects;

/**
 * Immutable state pairing a slot's verified track candidate with its current user feedback.
 */
public record SlotState(
        TrackCandidate track,
        FeedbackAction feedback
) {
    /**
     * Validates non-null track and feedback state.
     */
    public SlotState {
        Objects.requireNonNull(track, "track must not be null");
        Objects.requireNonNull(feedback, "feedback must not be null");
    }

    /**
     * Creates an unplayed initial slot state.
     */
    public static SlotState initial(TrackCandidate track) {
        return new SlotState(track, FeedbackAction.NONE);
    }

    /**
     * Transitions {@link FeedbackAction#NONE} to {@link FeedbackAction#PLAYED}; preserves existing saved/skipped feedback.
     */
    public SlotState markPlayed() {
        return feedback == FeedbackAction.NONE ? new SlotState(track, FeedbackAction.PLAYED) : this;
    }

    /**
     * Marks the track skipped unless it was already explicitly saved by the user.
     */
    public SlotState markSkipped() {
        return feedback == FeedbackAction.SAVED ? this : new SlotState(track, FeedbackAction.SKIPPED);
    }

    /**
     * Marks the track saved.
     */
    public SlotState markSaved() {
        return new SlotState(track, FeedbackAction.SAVED);
    }

    /**
     * Returns whether this slot has been marked skipped.
     */
    public boolean isSkipped() {
        return feedback == FeedbackAction.SKIPPED;
    }

    /**
     * Returns whether this slot has already been saved.
     */
    public boolean isSaved() {
        return feedback == FeedbackAction.SAVED;
    }

    /**
     * Returns a copy carrying an updated preview reference (e.g., after on-demand URL refresh).
     */
    public SlotState withPreview(PreviewReference updatedPreview) {
        return new SlotState(track.withPreview(updatedPreview), feedback);
    }
}
