package com.morningdj.core.state;

import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PlaybackToken;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.domain.TrackSlot;
import com.morningdj.core.state.PlaybackDecision.EnqueueLoop;
import com.morningdj.core.state.PlaybackDecision.KeepPlaying;
import com.morningdj.core.state.PlaybackDecision.PlayTrack;
import com.morningdj.core.state.PlaybackDecision.StopPlayback;
import com.morningdj.core.state.PlaybackDecision.StopReason;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotTransitionStateMachineTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 5);
    private final SlotTransitionStateMachine machine = new SlotTransitionStateMachine();

    @Test
    void launchStartsPrimaryAndHandlesMissingSlateGracefully() {
        SlateTransition missing = machine.onLaunch(null, true);
        assertNull(missing.updatedSlate());
        StopPlayback stop = assertInstanceOf(StopPlayback.class, missing.decision());
        assertEquals(StopReason.NO_SLATE_AVAILABLE, stop.reason());

        DailySlate slate = sampleSlate();
        SlateTransition launched = machine.onLaunch(slate, true);
        assertEquals(FeedbackAction.PLAYED, launched.updatedSlate().activeState().feedback());
        PlayTrack play = assertInstanceOf(PlayTrack.class, launched.decision());
        assertEquals("Midnight City", play.track().title());
        assertEquals(new PlaybackToken(DATE, TrackSlot.PRIMARY, 1), play.token());
        assertTrue(play.fromFallbackSlate());
    }

    @Test
    void loopsUpToThreeTimesThenStopsWithoutFourthLoop() {
        DailySlate slate = sampleSlate().markActivePlayed();

        SlateTransition loop2 = machine.onPlaybackNearlyFinished(slate, "2026-12-05|PRIMARY|1");
        EnqueueLoop enqueue2 = assertInstanceOf(EnqueueLoop.class, loop2.decision());
        assertEquals(2, enqueue2.nextToken().loopCount());
        assertEquals("2026-12-05|PRIMARY|1", enqueue2.expectedPreviousToken().encode());

        SlateTransition loop3 = machine.onPlaybackNearlyFinished(slate, enqueue2.nextToken().encode());
        EnqueueLoop enqueue3 = assertInstanceOf(EnqueueLoop.class, loop3.decision());
        assertEquals(3, enqueue3.nextToken().loopCount());
        assertEquals("2026-12-05|PRIMARY|2", enqueue3.expectedPreviousToken().encode());

        SlateTransition after3 = machine.onPlaybackNearlyFinished(slate, enqueue3.nextToken().encode());
        StopPlayback stop = assertInstanceOf(StopPlayback.class, after3.decision());
        assertEquals(StopReason.MAX_LOOPS_REACHED, stop.reason());
    }

    @Test
    void malformedTokenOnNearlyFinishedRecoversSafelyWithoutThrowing() {
        DailySlate slate = sampleSlate().skipActiveAndSwitchTo(TrackSlot.BACKUP_2);

        SlateTransition recovered = machine.onPlaybackNearlyFinished(slate, "corrupt|token|bad");
        EnqueueLoop enqueue = assertInstanceOf(EnqueueLoop.class, recovered.decision());
        assertEquals(TrackSlot.BACKUP_2, enqueue.nextToken().slot());
        assertEquals(2, enqueue.nextToken().loopCount());
        assertEquals("Khudi", enqueue.track().title());

        SlateTransition nullToken = machine.onPlaybackNearlyFinished(slate, null);
        EnqueueLoop enqueueFromNull = assertInstanceOf(EnqueueLoop.class, nullToken.decision());
        assertEquals(new PlaybackToken(DATE, TrackSlot.BACKUP_2, 2), enqueueFromNull.nextToken());
    }

    @Test
    void nextIntentWalksPrimaryToBackup2ToBackup3ThenExhausts() {
        DailySlate slate = sampleSlate();

        SlateTransition toBackup2 = machine.onNextOrChangeSong(slate);
        assertEquals(FeedbackAction.SKIPPED, toBackup2.updatedSlate().slotState(TrackSlot.PRIMARY).feedback());
        assertEquals(TrackSlot.BACKUP_2, toBackup2.updatedSlate().activeSlot());
        assertEquals(FeedbackAction.PLAYED, toBackup2.updatedSlate().activeState().feedback());
        PlayTrack play2 = assertInstanceOf(PlayTrack.class, toBackup2.decision());
        assertEquals("Khudi", play2.track().title());
        assertEquals(new PlaybackToken(DATE, TrackSlot.BACKUP_2, 1), play2.token());

        SlateTransition toBackup3 = machine.onNextOrChangeSong(toBackup2.updatedSlate());
        assertEquals(FeedbackAction.SKIPPED, toBackup3.updatedSlate().slotState(TrackSlot.BACKUP_2).feedback());
        assertEquals(TrackSlot.BACKUP_3, toBackup3.updatedSlate().activeSlot());
        PlayTrack play3 = assertInstanceOf(PlayTrack.class, toBackup3.decision());
        assertEquals("Holocene", play3.track().title());

        SlateTransition exhausted = machine.onNextOrChangeSong(toBackup3.updatedSlate());
        assertEquals(FeedbackAction.SKIPPED, exhausted.updatedSlate().slotState(TrackSlot.BACKUP_3).feedback());
        StopPlayback stop = assertInstanceOf(StopPlayback.class, exhausted.decision());
        assertEquals(StopReason.SLOTS_EXHAUSTED, stop.reason());

        // Subsequent launch on an exhausted slate stops cleanly rather than replaying a skipped track
        SlateTransition relaunch = machine.onLaunch(exhausted.updatedSlate(), false);
        assertEquals(new StopPlayback(StopReason.SLOTS_EXHAUSTED), relaunch.decision());
    }

    @Test
    void playbackFailedJumpsDirectlyToBackup3AndStopsIfBackup3Fails() {
        DailySlate slate = sampleSlate();

        SlateTransition recovered = machine.onPlaybackFailed(slate);
        assertEquals(FeedbackAction.SKIPPED, recovered.updatedSlate().slotState(TrackSlot.PRIMARY).feedback());
        assertEquals(TrackSlot.BACKUP_3, recovered.updatedSlate().activeSlot());
        PlayTrack play3 = assertInstanceOf(PlayTrack.class, recovered.decision());
        assertEquals("Holocene", play3.track().title());
        assertEquals(new PlaybackToken(DATE, TrackSlot.BACKUP_3, 1), play3.token());

        SlateTransition failedAgain = machine.onPlaybackFailed(recovered.updatedSlate());
        assertEquals(FeedbackAction.SKIPPED, failedAgain.updatedSlate().slotState(TrackSlot.BACKUP_3).feedback());
        StopPlayback stop = assertInstanceOf(StopPlayback.class, failedAgain.decision());
        assertEquals(StopReason.PLAYBACK_FAILED_EXHAUSTED, stop.reason());
    }

    @Test
    void saveIsIdempotentAndDoesNotBlockLaterNextIntentExhaustion() {
        DailySlate slate = sampleSlate();

        SlateTransition firstSave = machine.prepareSave(slate);
        assertFalse(firstSave.alreadySaved());
        assertEquals(FeedbackAction.SAVED, firstSave.updatedSlate().activeState().feedback());
        assertInstanceOf(KeepPlaying.class, firstSave.decision());

        SlateTransition duplicateSave = machine.prepareSave(firstSave.updatedSlate());
        assertTrue(duplicateSave.alreadySaved());
        assertEquals(FeedbackAction.SAVED, duplicateSave.updatedSlate().activeState().feedback());

        // Saving Backup #3 and then saying Next should stop cleanly while preserving SAVED on Backup #3
        DailySlate onBackup3 = duplicateSave.updatedSlate().skipActiveAndSwitchTo(TrackSlot.BACKUP_3);
        DailySlate savedBackup3 = machine.prepareSave(onBackup3).updatedSlate();
        SlateTransition nextAfterSavedBackup3 = machine.onNextOrChangeSong(savedBackup3);
        assertEquals(FeedbackAction.SAVED, nextAfterSavedBackup3.updatedSlate().slotState(TrackSlot.BACKUP_3).feedback());
        assertEquals(new StopPlayback(StopReason.SLOTS_EXHAUSTED), nextAfterSavedBackup3.decision());
    }

    @Test
    void validStaleSlotOrDateTokenIsIgnoredWithoutCorruptingActiveTrack() {
        DailySlate onBackup2 = sampleSlate().skipActiveAndSwitchTo(TrackSlot.BACKUP_2);

        SlateTransition staleSlot = machine.onPlaybackNearlyFinished(onBackup2, "2026-12-05|PRIMARY|1");
        KeepPlaying keepAfterStaleSlot = assertInstanceOf(KeepPlaying.class, staleSlot.decision());
        assertEquals("Khudi", keepAfterStaleSlot.track().title());

        SlateTransition staleDate = machine.onPlaybackNearlyFinished(onBackup2, "2026-12-04|BACKUP_2|1");
        KeepPlaying keepAfterStaleDate = assertInstanceOf(KeepPlaying.class, staleDate.decision());
        assertEquals("Khudi", keepAfterStaleDate.track().title());
    }

    private static DailySlate sampleSlate() {
        return DailySlate.of(
                DATE,
                TrackCandidate.of(
                        "Midnight City",
                        "M83",
                        "Hurry Up, We're Dreaming",
                        "synth-pop",
                        "High-energy synth opener",
                        PreviewReference.of(PreviewProvider.ITUNES, "101", "https://audio-ssl.itunes.apple.com/101.m4a"),
                        "yt-101"
                ),
                TrackCandidate.of(
                        "Khudi",
                        "The Local Train",
                        "Vaaqif",
                        "hindi-indie-rock",
                        "Different-vibe guitar switch",
                        PreviewReference.of(PreviewProvider.ITUNES, "102", "https://audio-ssl.itunes.apple.com/102.m4a"),
                        "yt-102"
                ),
                TrackCandidate.of(
                        "Holocene",
                        "Bon Iver",
                        "Bon Iver",
                        "indie-folk",
                        "Trusted comfort fallback",
                        PreviewReference.of(PreviewProvider.DEEZER, "103", "https://cdns-preview-1.dzcdn.net/103.mp3"),
                        "yt-103"
                )
        );
    }
}
