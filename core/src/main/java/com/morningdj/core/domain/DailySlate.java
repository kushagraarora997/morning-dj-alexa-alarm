package com.morningdj.core.domain;

import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable daily recommendation slate holding 3 track slots (Primary, different-vibe Backup #2,
 * and comfort Backup #3) along with the currently active slot pointer.
 */
public record DailySlate(
        LocalDate date,
        TrackSlot activeSlot,
        Map<TrackSlot, SlotState> slots
) {
    /**
     * Validates all 3 slots are present, enforces genre diversity between Pick #1 and Backup #2,
     * and wraps the slot map in an unmodifiable {@link EnumMap}.
     */
    public DailySlate {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(activeSlot, "activeSlot must not be null");
        Objects.requireNonNull(slots, "slots must not be null");

        EnumMap<TrackSlot, SlotState> copy = new EnumMap<>(TrackSlot.class);
        for (TrackSlot slot : TrackSlot.values()) {
            SlotState state = slots.get(slot);
            if (state == null) {
                throw new IllegalArgumentException("Missing slot state for " + slot);
            }
            copy.put(slot, state);
        }

        String primaryGenre = copy.get(TrackSlot.PRIMARY).track().genreCluster();
        String backup2Genre = copy.get(TrackSlot.BACKUP_2).track().genreCluster();
        if (primaryGenre.equalsIgnoreCase(backup2Genre)) {
            throw new IllegalArgumentException(
                    "BACKUP_2 must use a different genreCluster than PRIMARY (found '" + primaryGenre + "')"
            );
        }

        slots = Collections.unmodifiableMap(copy);
    }

    /**
     * Builds a fresh daily slate active at {@link TrackSlot#PRIMARY}.
     */
    public static DailySlate of(
            LocalDate date,
            TrackCandidate primary,
            TrackCandidate backup2,
            TrackCandidate backup3
    ) {
        EnumMap<TrackSlot, SlotState> initialSlots = new EnumMap<>(TrackSlot.class);
        initialSlots.put(TrackSlot.PRIMARY, SlotState.initial(primary));
        initialSlots.put(TrackSlot.BACKUP_2, SlotState.initial(backup2));
        initialSlots.put(TrackSlot.BACKUP_3, SlotState.initial(backup3));
        return new DailySlate(date, TrackSlot.PRIMARY, initialSlots);
    }

    /**
     * Returns the {@link SlotState} for the requested slot.
     */
    public SlotState slotState(TrackSlot slot) {
        Objects.requireNonNull(slot, "slot must not be null");
        return slots.get(slot);
    }

    /**
     * Returns the currently active {@link SlotState}.
     */
    public SlotState activeState() {
        return slots.get(activeSlot);
    }

    /**
     * Returns the currently active {@link TrackCandidate}.
     */
    public TrackCandidate activeTrack() {
        return activeState().track();
    }

    /**
     * Returns true when the active slot has not been skipped.
     */
    public boolean isActiveSlotPlayable() {
        return !activeState().isSkipped();
    }

    /**
     * Returns true when the active slot has already been saved.
     */
    public boolean isActiveSlotSaved() {
        return activeState().isSaved();
    }

    /**
     * Marks the active slot {@link FeedbackAction#PLAYED} if still {@link FeedbackAction#NONE}.
     */
    public DailySlate markActivePlayed() {
        SlotState updated = activeState().markPlayed();
        return updated.equals(activeState()) ? this : withSlotState(activeSlot, updated, activeSlot);
    }

    /**
     * Marks the active slot {@link FeedbackAction#SAVED}.
     */
    public DailySlate markActiveSaved() {
        return withSlotState(activeSlot, activeState().markSaved(), activeSlot);
    }

    /**
     * Marks the active slot skipped (unless already saved) without changing {@code activeSlot}.
     */
    public DailySlate markActiveSkipped() {
        SlotState updated = activeState().markSkipped();
        return updated.equals(activeState()) ? this : withSlotState(activeSlot, updated, activeSlot);
    }

    /**
     * Finds the next unskipped slot strictly after {@link #activeSlot} in order
     * ({@code PRIMARY -> BACKUP_2 -> BACKUP_3}).
     */
    public Optional<TrackSlot> findNextUnskippedSlot() {
        return findNextUnskippedAfter(activeSlot);
    }

    /**
     * Marks the active slot skipped (unless saved) and switches {@code activeSlot} to {@code nextActive}.
     */
    public DailySlate skipActiveAndSwitchTo(TrackSlot nextActive) {
        Objects.requireNonNull(nextActive, "nextActive must not be null");
        EnumMap<TrackSlot, SlotState> updated = new EnumMap<>(slots);
        updated.put(activeSlot, activeState().markSkipped());
        return new DailySlate(date, nextActive, updated);
    }

    /**
     * Returns an updated copy with the active track's preview URL replaced.
     */
    public DailySlate withActivePreview(PreviewReference updatedPreview) {
        return withSlotState(activeSlot, activeState().withPreview(updatedPreview), activeSlot);
    }

    private Optional<TrackSlot> findNextUnskippedAfter(TrackSlot start) {
        Optional<TrackSlot> cursor = start.next();
        while (cursor.isPresent()) {
            TrackSlot candidate = cursor.get();
            if (!slotState(candidate).isSkipped()) {
                return Optional.of(candidate);
            }
            cursor = candidate.next();
        }
        return Optional.empty();
    }

    private DailySlate withSlotState(TrackSlot slot, SlotState updatedState, TrackSlot nextActive) {
        EnumMap<TrackSlot, SlotState> updated = new EnumMap<>(slots);
        updated.put(slot, updatedState);
        return new DailySlate(date, nextActive, updated);
    }
}
