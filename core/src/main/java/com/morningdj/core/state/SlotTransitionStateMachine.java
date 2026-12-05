package com.morningdj.core.state;

import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.PlaybackToken;
import com.morningdj.core.domain.TrackSlot;
import com.morningdj.core.state.PlaybackDecision.EnqueueLoop;
import com.morningdj.core.state.PlaybackDecision.KeepPlaying;
import com.morningdj.core.state.PlaybackDecision.PlayTrack;
import com.morningdj.core.state.PlaybackDecision.StopPlayback;
import com.morningdj.core.state.PlaybackDecision.StopReason;
import com.morningdj.core.util.LogDiagnostics;

import java.util.Optional;

/**
 * Pure, side-effect-free state machine governing Morning DJ's 2x-3x preview looping,
 * 3-slot skip progression ({@code PRIMARY -> BACKUP_2 -> BACKUP_3 -> stop}),
 * {@code PlaybackFailed} recovery, and idempotent song saving.
 */
public final class SlotTransitionStateMachine {
    /**
     * Default loop cap for a 30-second official preview (~90 seconds total wake-up playback).
     */
    public static final int DEFAULT_MAX_LOOPS = 3;

    private static final System.Logger LOGGER = System.getLogger(SlotTransitionStateMachine.class.getName());

    private final int maxLoops;

    /**
     * Creates a state machine with {@link #DEFAULT_MAX_LOOPS}.
     */
    public SlotTransitionStateMachine() {
        this(DEFAULT_MAX_LOOPS);
    }

    /**
     * Creates a state machine with an explicit positive maximum loop count.
     */
    public SlotTransitionStateMachine(int maxLoops) {
        if (maxLoops < 1) {
            throw new IllegalArgumentException("maxLoops must be >= 1, got " + maxLoops);
        }
        this.maxLoops = maxLoops;
    }

    /**
     * Returns configured loop ceiling per slot.
     */
    public int maxLoops() {
        return maxLoops;
    }

    /**
     * Handles skill launch / routine playback start using today's slate or a fallback cached slate.
     */
    public SlateTransition onLaunch(DailySlate slate, boolean fromFallbackSlate) {
        if (slate == null) {
            return SlateTransition.of(null, new StopPlayback(StopReason.NO_SLATE_AVAILABLE));
        }
        if (!slate.isActiveSlotPlayable()) {
            return SlateTransition.of(slate, new StopPlayback(StopReason.SLOTS_EXHAUSTED));
        }
        return startActiveSlot(slate, fromFallbackSlate);
    }

    /**
     * Handles {@code AudioPlayer.PlaybackNearlyFinished} by enqueueing the next 30-second loop
     * up to {@link #maxLoops}, or stopping cleanly once the ceiling is reached.
     *
     * <p>Malformatted or null tokens recover safely to loop #1 of the active slot.
     * Valid tokens belonging to an older slate date or previously replaced slot are ignored with
     * {@link KeepPlaying} so out-of-order callbacks cannot enqueue the wrong track.</p>
     */
    public SlateTransition onPlaybackNearlyFinished(DailySlate slate, String rawToken) {
        if (slate == null) {
            return SlateTransition.of(null, new StopPlayback(StopReason.NO_SLATE_AVAILABLE));
        }
        if (!slate.isActiveSlotPlayable()) {
            return SlateTransition.of(slate, new StopPlayback(StopReason.SLOTS_EXHAUSTED));
        }

        Optional<PlaybackToken> parsed = PlaybackToken.tryParse(rawToken);
        if (parsed.isPresent()) {
            PlaybackToken token = parsed.get();
            if (!token.date().equals(slate.date()) || token.slot() != slate.activeSlot()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-TOKEN-STALE] Ignoring out-of-order token={0} activeDate={1} activeSlot={2}",
                        token.encode(), slate.date(), slate.activeSlot());
                return SlateTransition.of(slate, new KeepPlaying(slate.activeTrack()));
            }
        } else if (rawToken != null && !rawToken.isBlank()) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-TOKEN-MALFORMED] Recovering invalid AudioPlayer token={0} to {1}|{2}|1",
                    LogDiagnostics.truncate(rawToken, 80), slate.date(), slate.activeSlot());
        }

        PlaybackToken currentToken = parsed.orElseGet(() -> PlaybackToken.initial(
                slate.date(),
                slate.activeSlot()
        ));

        if (currentToken.loopCount() >= maxLoops) {
            return SlateTransition.of(slate, new StopPlayback(StopReason.MAX_LOOPS_REACHED));
        }

        return SlateTransition.of(
                slate,
                new EnqueueLoop(slate.activeTrack(), currentToken.nextLoop(), currentToken)
        );
    }

    /**
     * Handles {@code AMAZON.NextIntent} / {@code ChangeSongIntent}, marking the current slot skipped
     * (unless already saved) and switching playback to the next unskipped backup slot until slots are exhausted.
     */
    public SlateTransition onNextOrChangeSong(DailySlate slate) {
        if (slate == null) {
            return SlateTransition.of(null, new StopPlayback(StopReason.NO_SLATE_AVAILABLE));
        }
        Optional<TrackSlot> nextSlot = slate.findNextUnskippedSlot();
        return advanceOrStop(slate, nextSlot, StopReason.SLOTS_EXHAUSTED);
    }

    /**
     * Handles {@code AudioPlayer.PlaybackFailed} by jumping directly to comfort fallback {@code BACKUP_3},
     * or stopping cleanly if {@code BACKUP_3} itself has failed or was already skipped.
     */
    public SlateTransition onPlaybackFailed(DailySlate slate) {
        if (slate == null) {
            return SlateTransition.of(null, new StopPlayback(StopReason.NO_SLATE_AVAILABLE));
        }
        Optional<TrackSlot> comfortFallback =
                (slate.activeSlot() != TrackSlot.BACKUP_3 && !slate.slotState(TrackSlot.BACKUP_3).isSkipped())
                        ? Optional.of(TrackSlot.BACKUP_3)
                        : Optional.empty();
        return advanceOrStop(slate, comfortFallback, StopReason.PLAYBACK_FAILED_EXHAUSTED);
    }

    private SlateTransition advanceOrStop(
            DailySlate slate,
            Optional<TrackSlot> targetSlot,
            StopReason exhaustedReason
    ) {
        if (targetSlot.isEmpty()) {
            return SlateTransition.of(slate.markActiveSkipped(), new StopPlayback(exhaustedReason));
        }
        return startActiveSlot(slate.skipActiveAndSwitchTo(targetSlot.get()), false);
    }

    /**
     * Prepares an idempotent save transition for {@code SaveSongIntent}.
     * Callers should only execute side effects (YouTube like/playlist + Telegram alert) when
     * {@link SlateTransition#alreadySaved()} is {@code false} and {@link SlateTransition#updatedSlate()} is non-null.
     */
    public SlateTransition prepareSave(DailySlate slate) {
        if (slate == null) {
            return SlateTransition.of(null, new StopPlayback(StopReason.NO_SLATE_AVAILABLE));
        }
        if (slate.isActiveSlotSaved()) {
            return new SlateTransition(slate, new KeepPlaying(slate.activeTrack()), true);
        }
        DailySlate savedSlate = slate.markActiveSaved();
        return new SlateTransition(savedSlate, new KeepPlaying(savedSlate.activeTrack()), false);
    }

    private SlateTransition startActiveSlot(DailySlate slate, boolean fromFallbackSlate) {
        DailySlate played = slate.markActivePlayed();
        PlaybackToken initialToken = PlaybackToken.initial(played.date(), played.activeSlot());
        return SlateTransition.of(
                played,
                new PlayTrack(played.activeTrack(), initialToken, fromFallbackSlate)
        );
    }
}
