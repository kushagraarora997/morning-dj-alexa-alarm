package com.morningdj.alexa;

import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.SlateDateResolver;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.domain.TrackSlot;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.port.NotificationSender.NotificationResult;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.port.SlateRepository;
import com.morningdj.core.port.TrackHistoryRepository;
import com.morningdj.core.port.YouTubeFeedbackWriter;
import com.morningdj.core.state.PlaybackDecision;
import com.morningdj.core.state.PlaybackDecision.PlayTrack;
import com.morningdj.core.state.PlaybackDecision.StopPlayback;
import com.morningdj.core.state.PlaybackDecision.StopReason;
import com.morningdj.core.state.SlateTransition;
import com.morningdj.core.state.SlotTransitionStateMachine;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.youtube.YouTubeOAuthException;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Application service coordinating DynamoDB slate retrieval, on-demand preview URL refresh,
 * state-machine transitions, YouTube feedback persistence, and Telegram notifications for Alexa.
 */
public final class MorningDjSkillService {

    /**
     * Clients needed only during {@code SaveSongIntent} execution.
     */
    public record SaveClients(
            YouTubeFeedbackWriter feedbackWriter,
            NotificationSender notifier,
            String playlistName
    ) {
        public SaveClients {
            Objects.requireNonNull(feedbackWriter, "feedbackWriter must not be null");
            Objects.requireNonNull(notifier, "notifier must not be null");
            if (playlistName == null || playlistName.isBlank()) {
                throw new IllegalArgumentException("playlistName must not be blank");
            }
            playlistName = playlistName.trim();
        }
    }

    /**
     * Outcome for voice playback transitions ({@code LaunchRequest}, {@code AMAZON.NextIntent},
     * {@code ChangeSongIntent}, {@code AMAZON.ResumeIntent}, {@code PlaybackFailed}).
     */
    public record VoicePlaybackResult(
            PlaybackDecision decision,
            String speechText,
            Optional<TrackCandidate> cardTrack
    ) {
    }

    /**
     * Outcome for voice {@code SaveSongIntent} invocations.
     */
    public record SaveVoiceResult(
            boolean saved,
            boolean alreadySaved,
            String speechText,
            Optional<TrackCandidate> cardTrack
    ) {
    }

    private record LoadedSlate(DailySlate slate, boolean fromFallback) {
    }

    private static final System.Logger LOGGER = System.getLogger(MorningDjSkillService.class.getName());

    private final SlateRepository slateRepository;
    private final TrackHistoryRepository historyRepository;
    private final PreviewResolver previewResolver;
    private final SlotTransitionStateMachine stateMachine;
    private final SlateDateResolver dateResolver;
    private final Clock clock;
    private final Supplier<SaveClients> saveClientsSupplier;

    /**
     * Creates a skill service with explicit dependencies for production or unit testing.
     */
    public MorningDjSkillService(
            SlateRepository slateRepository,
            TrackHistoryRepository historyRepository,
            PreviewResolver previewResolver,
            SlotTransitionStateMachine stateMachine,
            SlateDateResolver dateResolver,
            Clock clock,
            Supplier<SaveClients> saveClientsSupplier
    ) {
        this.slateRepository = Objects.requireNonNull(slateRepository, "slateRepository must not be null");
        this.historyRepository = Objects.requireNonNull(historyRepository, "historyRepository must not be null");
        this.previewResolver = Objects.requireNonNull(previewResolver, "previewResolver must not be null");
        this.stateMachine = Objects.requireNonNull(stateMachine, "stateMachine must not be null");
        this.dateResolver = Objects.requireNonNull(dateResolver, "dateResolver must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.saveClientsSupplier = Objects.requireNonNull(saveClientsSupplier, "saveClientsSupplier must not be null");
    }

    /**
     * Starts wake-up playback from today's slate or falls back to {@code SLATE#LATEST}.
     */
    public VoicePlaybackResult launchPlayback() {
        Optional<LoadedSlate> loaded = loadPlayableSlate();
        if (loaded.isEmpty()) {
            LOGGER.log(System.Logger.Level.WARNING, "[MDJ-ALEXA-NO-SLATE] launchPlayback found no slate");
            return new VoicePlaybackResult(
                    new StopPlayback(StopReason.NO_SLATE_AVAILABLE),
                    "Good morning! I couldn't find today's playlist yet. Please check your nightly recommender.",
                    Optional.empty()
            );
        }

        DailySlate slate = loaded.get().slate();
        boolean fromFallback = loaded.get().fromFallback();
        if (slate.isActiveSlotPlayable()) {
            slate = refreshPreviewIfNeeded(slate, slate.activeSlot(), false);
        }

        SlateTransition transition = stateMachine.onLaunch(slate, fromFallback);
        return finalizePlaybackTransition(transition, fromFallback, false);
    }

    /**
     * Resumes playback on the active slot starting fresh at loop #1.
     */
    public VoicePlaybackResult resumePlayback() {
        Optional<LoadedSlate> loaded = loadPlayableSlate();
        if (loaded.isEmpty()) {
            return new VoicePlaybackResult(
                    new StopPlayback(StopReason.NO_SLATE_AVAILABLE),
                    "There is no Morning DJ track available to resume right now.",
                    Optional.empty()
            );
        }

        DailySlate slate = loaded.get().slate();
        boolean fromFallback = loaded.get().fromFallback();
        if (slate.isActiveSlotPlayable()) {
            slate = refreshPreviewIfNeeded(slate, slate.activeSlot(), false);
        }

        SlateTransition transition = stateMachine.onLaunch(slate, fromFallback);
        if (transition.decision() instanceof PlayTrack play) {
            persistTransition(slate, transition, true);
            String speech = "Resuming " + play.track().title() + " by " + play.track().artist() + ".";
            return new VoicePlaybackResult(play, speech, Optional.of(play.track()));
        }
        return finalizePlaybackTransition(transition, fromFallback, false);
    }

    /**
     * Advances loop state for {@code AudioPlayer.PlaybackNearlyFinished}.
     */
    public PlaybackDecision onPlaybackNearlyFinished(String rawToken) {
        Optional<LoadedSlate> loaded = loadPlayableSlate();
        if (loaded.isEmpty()) {
            return new StopPlayback(StopReason.NO_SLATE_AVAILABLE);
        }
        SlateTransition transition = stateMachine.onPlaybackNearlyFinished(loaded.get().slate(), rawToken);
        return transition.decision();
    }

    /**
     * Marks the active track skipped and switches immediately to the next vibe/backup slot.
     */
    public VoicePlaybackResult skipToNextSong() {
        Optional<LoadedSlate> loaded = loadPlayableSlate();
        if (loaded.isEmpty()) {
            return new VoicePlaybackResult(
                    new StopPlayback(StopReason.NO_SLATE_AVAILABLE),
                    "There is no active Morning DJ slate right now.",
                    Optional.empty()
            );
        }

        DailySlate previousSlate = loaded.get().slate();
        TrackCandidate skippedTrack = previousSlate.activeTrack();
        boolean wasAlreadySaved = previousSlate.isActiveSlotSaved();

        SlateTransition transition = stateMachine.onNextOrChangeSong(previousSlate);
        if (!wasAlreadySaved) {
            historyRepository.recordOutcome(
                    skippedTrack,
                    FeedbackAction.SKIPPED,
                    clock.instant(),
                    skippedTrack.youtubeVideoId()
            );
        }

        if (transition.decision() instanceof PlayTrack play && transition.updatedSlate() != null) {
            DailySlate refreshedSlate = refreshPreviewIfNeeded(
                    transition.updatedSlate(),
                    transition.updatedSlate().activeSlot(),
                    false
            );
            SlateTransition refreshedTransition = stateMachine.onLaunch(refreshedSlate, loaded.get().fromFallback());
            if (refreshedTransition.decision() instanceof PlayTrack refreshedPlay) {
                persistTransition(previousSlate, refreshedTransition, true);
                String speech = "Switching vibes to " + refreshedPlay.track().title()
                        + " by " + refreshedPlay.track().artist() + ".";
                LOGGER.log(System.Logger.Level.INFO,
                        "[MDJ-ALEXA-NEXT] skipped={0} nextSlot={1} nextKey={2}",
                        skippedTrack.trackKey(), refreshedSlate.activeSlot(), refreshedPlay.track().trackKey());
                return new VoicePlaybackResult(refreshedPlay, speech, Optional.of(refreshedPlay.track()));
            }
        }

        persistTransition(previousSlate, transition, false);
        LOGGER.log(System.Logger.Level.INFO,
                "[MDJ-ALEXA-EXHAUSTED] reason=next skipped={0}", skippedTrack.trackKey());
        return new VoicePlaybackResult(
                transition.decision(),
                "That was the last Morning DJ pick for today. Have a wonderful morning!",
                Optional.empty()
        );
    }

    /**
     * Recovers from {@code AudioPlayer.PlaybackFailed} by switching to comfort fallback {@code BACKUP_3}
     * with a freshly refreshed preview URL.
     */
    public VoicePlaybackResult handlePlaybackFailed(String failedToken, String errorDetail) {
        LOGGER.log(System.Logger.Level.WARNING,
                "[MDJ-ALEXA-PLAYBACK-FAILED] token={0} error={1}",
                LogDiagnostics.truncate(failedToken, 80),
                LogDiagnostics.truncate(errorDetail, 160));

        Optional<LoadedSlate> loaded = loadPlayableSlate();
        if (loaded.isEmpty()) {
            return new VoicePlaybackResult(
                    new StopPlayback(StopReason.NO_SLATE_AVAILABLE),
                    "Morning DJ could not load a backup track.",
                    Optional.empty()
            );
        }

        DailySlate previousSlate = loaded.get().slate();
        SlateTransition transition = stateMachine.onPlaybackFailed(previousSlate);
        if (transition.decision() instanceof PlayTrack && transition.updatedSlate() != null) {
            DailySlate refreshedSlate = refreshPreviewIfNeeded(
                    transition.updatedSlate(),
                    transition.updatedSlate().activeSlot(),
                    true
            );
            SlateTransition refreshedTransition = stateMachine.onLaunch(refreshedSlate, loaded.get().fromFallback());
            if (refreshedTransition.decision() instanceof PlayTrack refreshedPlay) {
                persistTransition(previousSlate, refreshedTransition, true);
                String speech = "Playing a backup track: " + refreshedPlay.track().title()
                        + " by " + refreshedPlay.track().artist() + ".";
                return new VoicePlaybackResult(refreshedPlay, speech, Optional.of(refreshedPlay.track()));
            }
        }

        persistTransition(previousSlate, transition, false);
        return new VoicePlaybackResult(
                transition.decision(),
                "Morning DJ could not play audio right now. Please try again later.",
                Optional.empty()
        );
    }

    /**
     * Idempotently likes and saves the currently active track to YouTube Music and sends a Telegram note.
     */
    public SaveVoiceResult saveActiveSong() {
        Optional<LoadedSlate> loaded = loadPlayableSlate();
        if (loaded.isEmpty()) {
            return new SaveVoiceResult(
                    false,
                    false,
                    "There is no active Morning DJ song to save right now.",
                    Optional.empty()
            );
        }

        DailySlate currentSlate = loaded.get().slate();
        SlateTransition transition = stateMachine.prepareSave(currentSlate);
        TrackCandidate activeTrack = currentSlate.activeTrack();

        if (transition.alreadySaved()) {
            LOGGER.log(System.Logger.Level.INFO,
                    "[MDJ-ALEXA-SAVE-IDEMPOTENT] key={0} slot={1}",
                    activeTrack.trackKey(), currentSlate.activeSlot());
            return new SaveVoiceResult(
                    true,
                    true,
                    "Already saved " + activeTrack.title() + " by " + activeTrack.artist()
                            + " to your discography.",
                    Optional.of(activeTrack)
            );
        }

        SaveClients clients;
        try {
            clients = saveClientsSupplier.get();
            Optional<String> videoId = activeTrack.youtubeVideoId();
            if (videoId.isEmpty()) {
                videoId = clients.feedbackWriter().resolveVideoId(activeTrack);
            }
            if (videoId.isEmpty()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-ALEXA-SAVE-NOT-FOUND] key={0}", activeTrack.trackKey());
                return new SaveVoiceResult(
                        false,
                        false,
                        "I couldn't find " + activeTrack.title() + " by " + activeTrack.artist()
                                + " on YouTube Music right now.",
                        Optional.of(activeTrack)
                );
            }

            String resolvedId = videoId.get();
            clients.feedbackWriter().likeVideo(resolvedId);
            clients.feedbackWriter().addToPlaylist(resolvedId, clients.playlistName());

            TrackCandidate enrichedTrack = activeTrack.youtubeVideoId().isPresent()
                    ? activeTrack
                    : activeTrack.withYoutubeVideoId(resolvedId);
            DailySlate updatedSlate = markActiveSavedWithVideoId(currentSlate, enrichedTrack);
            slateRepository.update(updatedSlate);
            historyRepository.recordOutcome(
                    enrichedTrack,
                    FeedbackAction.SAVED,
                    clock.instant(),
                    Optional.of(resolvedId)
            );

            NotificationResult notifyResult = clients.notifier().sendSavedSong(
                    enrichedTrack,
                    clients.playlistName(),
                    Optional.of(resolvedId)
            );
            if (!notifyResult.delivered()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-ALEXA-TELEGRAM-WARN] key={0} status={1} msg={2}",
                        enrichedTrack.trackKey(), notifyResult.statusCode(), notifyResult.message());
            }

            LOGGER.log(System.Logger.Level.INFO,
                    "[MDJ-ALEXA-SAVED] key={0} videoId={1} telegramDelivered={2}",
                    enrichedTrack.trackKey(), resolvedId, notifyResult.delivered());
            return new SaveVoiceResult(
                    true,
                    false,
                    "Saved " + enrichedTrack.title() + " by " + enrichedTrack.artist()
                            + " to your YouTube Music likes and " + clients.playlistName() + ".",
                    Optional.of(enrichedTrack)
            );
        } catch (YouTubeOAuthException ex) {
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-ALEXA-SAVE-OAUTH] key={0} err={1}",
                    activeTrack.trackKey(), LogDiagnostics.describeException(ex));
            return new SaveVoiceResult(
                    false,
                    false,
                    "Your YouTube authorization has expired, so I couldn't save " + activeTrack.title()
                            + ". Please check your Telegram alert to reconnect.",
                    Optional.of(activeTrack)
            );
        } catch (RuntimeException ex) {
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-ALEXA-SAVE-ERROR] key={0} err={1}",
                    activeTrack.trackKey(), LogDiagnostics.describeException(ex));
            return new SaveVoiceResult(
                    false,
                    false,
                    "Sorry, I hit a temporary snag saving " + activeTrack.title() + ". Please ask me again.",
                    Optional.of(activeTrack)
            );
        }
    }

    /**
     * Returns metadata about the currently active track for Help or Previous intents.
     */
    public Optional<TrackCandidate> currentActiveTrack() {
        return loadPlayableSlate().map(loaded -> loaded.slate().activeTrack());
    }

    private Optional<LoadedSlate> loadPlayableSlate() {
        LocalDate today = dateResolver.today();
        Optional<DailySlate> todaySlate = slateRepository.findByDate(today);
        if (todaySlate.isPresent()) {
            return Optional.of(new LoadedSlate(todaySlate.get(), false));
        }
        return slateRepository.findLatestSlate().map(latest -> new LoadedSlate(latest, true));
    }

    private DailySlate refreshPreviewIfNeeded(DailySlate slate, TrackSlot slot, boolean forceRefresh) {
        TrackCandidate track = slate.slotState(slot).track();
        PreviewReference current = track.preview();
        if (!forceRefresh && current.provider() != PreviewProvider.DEEZER) {
            return slate;
        }
        Optional<PreviewReference> refreshed = previewResolver.refreshPreview(current);
        if (refreshed.isEmpty()) {
            refreshed = previewResolver.resolvePreview(track.artist(), track.title());
        }
        if (refreshed.isEmpty() || refreshed.get().equals(current)) {
            return slate;
        }
        LOGGER.log(System.Logger.Level.INFO,
                "[MDJ-ALEXA-PREVIEW-REFRESH] slot={0} provider={1} key={2}",
                slot, refreshed.get().provider(), track.trackKey());
        return slate.withActivePreview(refreshed.get());
    }

    private VoicePlaybackResult finalizePlaybackTransition(
            SlateTransition transition,
            boolean fromFallback,
            boolean forceRecordPlayed
    ) {
        if (transition.updatedSlate() != null) {
            boolean shouldRecordPlayed = forceRecordPlayed || (transition.decision() instanceof PlayTrack);
            persistTransition(null, transition, shouldRecordPlayed);
        }
        if (transition.decision() instanceof PlayTrack play) {
            String greetingPrefix = fromFallback
                    ? "Good morning! Playing a recent favorite: "
                    : "Good morning! Here's today's pick: ";
            String reason = play.track().reasonSummary().isBlank()
                    ? ""
                    : " " + ensureSentenceEnding(play.track().reasonSummary());
            String speech = greetingPrefix + play.track().title() + " by " + play.track().artist() + "." + reason;
            return new VoicePlaybackResult(play, speech, Optional.of(play.track()));
        }
        return new VoicePlaybackResult(
                transition.decision(),
                "You've already heard all of today's Morning DJ picks. Have a great day!",
                Optional.empty()
        );
    }

    private void persistTransition(DailySlate previousSlate, SlateTransition transition, boolean recordPlayed) {
        DailySlate updated = transition.updatedSlate();
        if (updated == null) {
            return;
        }
        boolean previewChanged = previousSlate != null
                && !updated.activeTrack().preview().equals(previousSlate.slotState(updated.activeSlot()).track().preview());
        if (previousSlate == null || !updated.equals(previousSlate) || previewChanged) {
            slateRepository.update(updated);
        }
        if (recordPlayed && updated.isActiveSlotPlayable()) {
            TrackCandidate active = updated.activeTrack();
            historyRepository.recordOutcome(
                    active,
                    FeedbackAction.PLAYED,
                    clock.instant(),
                    active.youtubeVideoId()
            );
        }
    }

    private static DailySlate markActiveSavedWithVideoId(DailySlate slate, TrackCandidate enrichedTrack) {
        DailySlate saved = slate.markActiveSaved();
        // If active track originally lacked youtubeVideoId, update via skip/state map cleanly by preview-preserving copy
        if (enrichedTrack.equals(saved.activeTrack())) {
            return saved;
        }
        java.util.EnumMap<TrackSlot, com.morningdj.core.domain.SlotState> copy = new java.util.EnumMap<>(saved.slots());
        copy.put(saved.activeSlot(), new com.morningdj.core.domain.SlotState(enrichedTrack, FeedbackAction.SAVED));
        return new DailySlate(saved.date(), saved.activeSlot(), copy);
    }

    private static String ensureSentenceEnding(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        char last = trimmed.charAt(trimmed.length() - 1);
        return (last == '.' || last == '!' || last == '?') ? trimmed : trimmed + ".";
    }
}
