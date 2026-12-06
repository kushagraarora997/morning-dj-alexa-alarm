package com.morningdj.alexa;

import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.dispatcher.request.handler.RequestHandler;
import com.amazon.ask.model.Response;
import com.amazon.ask.model.SessionEndedRequest;
import com.amazon.ask.model.interfaces.audioplayer.PlaybackFinishedRequest;
import com.amazon.ask.model.interfaces.audioplayer.PlaybackStartedRequest;
import com.amazon.ask.model.interfaces.audioplayer.PlaybackStoppedRequest;
import com.amazon.ask.model.interfaces.system.ExceptionEncounteredRequest;
import com.morningdj.alexa.MorningDjSkillService.VoicePlaybackResult;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.util.LogDiagnostics;

import java.util.Objects;
import java.util.Optional;

import static com.amazon.ask.request.Predicates.intentName;
import static com.amazon.ask.request.Predicates.requestType;

/**
 * Standard ASK {@code AudioPlayer}, session lifecycle, help/fallback, and system-error handlers.
 */
public final class StandardControlHandlers {

    private static final System.Logger LOGGER = System.getLogger(StandardControlHandlers.class.getName());
    private static final String CARD_TITLE = "Morning DJ";

    private StandardControlHandlers() {
    }

    /**
     * Handles {@code AMAZON.PauseIntent} (directive-only {@code AudioPlayer.Stop}) and
     * {@code AMAZON.StopIntent} / {@code AMAZON.CancelIntent} (spoken goodbye + {@code AudioPlayer.Stop}).
     */
    public static final class PauseOrStopHandler implements RequestHandler {

        @Override
        public boolean canHandle(HandlerInput input) {
            return input.matches(
                    intentName("AMAZON.PauseIntent")
                            .or(intentName("AMAZON.StopIntent"))
                            .or(intentName("AMAZON.CancelIntent"))
            );
        }

        @Override
        public Optional<Response> handle(HandlerInput input) {
            if (input.matches(intentName("AMAZON.PauseIntent"))) {
                return AudioDirectiveSupport.buildStop(input, Optional.empty(), null, null);
            }
            return AudioDirectiveSupport.buildStop(
                    input,
                    Optional.of("Goodbye from Morning DJ. Have a great day!"),
                    CARD_TITLE,
                    "Morning DJ stopped."
            );
        }
    }

    /**
     * Handles {@code AMAZON.ResumeIntent} and {@code AMAZON.StartOverIntent} by resuming the active track.
     */
    public static final class ResumeHandler implements RequestHandler {

        private final MorningDjSkillService service;

        public ResumeHandler(MorningDjSkillService service) {
            this.service = Objects.requireNonNull(service, "service must not be null");
        }

        @Override
        public boolean canHandle(HandlerInput input) {
            return input.matches(intentName("AMAZON.ResumeIntent").or(intentName("AMAZON.StartOverIntent")));
        }

        @Override
        public Optional<Response> handle(HandlerInput input) {
            VoicePlaybackResult result = service.resumePlayback();
            return AudioDirectiveSupport.renderVoicePlayback(input, result, CARD_TITLE);
        }
    }

    /**
     * Handles {@code AMAZON.HelpIntent}, {@code AMAZON.PreviousIntent}, and {@code AMAZON.FallbackIntent}.
     */
    public static final class HelpAndFallbackHandler implements RequestHandler {

        private final MorningDjSkillService service;

        public HelpAndFallbackHandler(MorningDjSkillService service) {
            this.service = Objects.requireNonNull(service, "service must not be null");
        }

        @Override
        public boolean canHandle(HandlerInput input) {
            return input.matches(
                    intentName("AMAZON.HelpIntent")
                            .or(intentName("AMAZON.PreviousIntent"))
                            .or(intentName("AMAZON.FallbackIntent"))
            );
        }

        @Override
        public Optional<Response> handle(HandlerInput input) {
            Optional<TrackCandidate> active = service.currentActiveTrack();
            if (input.matches(intentName("AMAZON.PreviousIntent"))) {
                return AudioDirectiveSupport.buildSpeechKeepAudio(
                        input,
                        "Morning DJ plays fresh previews moving forward. Say next to switch vibes, or save this song to keep it.",
                        CARD_TITLE,
                        active
                );
            }
            if (input.matches(intentName("AMAZON.FallbackIntent"))) {
                return AudioDirectiveSupport.buildSpeechKeepAudio(
                        input,
                        "I didn't catch that. You can say save this song, next song, pause, or stop.",
                        CARD_TITLE,
                        active
                );
            }
            return AudioDirectiveSupport.buildSpeechKeepAudio(
                    input,
                    "Welcome to Morning DJ. Say next song to switch to a different vibe, save this song to add it to YouTube Music and Telegram, or stop anytime.",
                    CARD_TITLE,
                    active
            );
        }
    }

    /**
     * Handles passive {@code AudioPlayer} lifecycle notifications and {@link SessionEndedRequest}.
     */
    public static final class LifecycleNoOpHandler implements RequestHandler {

        @Override
        public boolean canHandle(HandlerInput input) {
            return input.matches(
                    requestType(PlaybackStartedRequest.class)
                            .or(requestType(PlaybackFinishedRequest.class))
                            .or(requestType(PlaybackStoppedRequest.class))
                            .or(requestType(SessionEndedRequest.class))
            );
        }

        @Override
        public Optional<Response> handle(HandlerInput input) {
            LOGGER.log(System.Logger.Level.DEBUG,
                    "[MDJ-ALEXA-LIFECYCLE] type={0}",
                    input.getRequestEnvelope().getRequest().getType());
            return input.getResponseBuilder().build();
        }
    }

    /**
     * Logs {@code System.ExceptionEncountered} payloads cleanly for CloudWatch diagnostics.
     */
    public static final class SystemExceptionHandler implements RequestHandler {

        @Override
        public boolean canHandle(HandlerInput input) {
            return input.matches(requestType(ExceptionEncounteredRequest.class));
        }

        @Override
        public Optional<Response> handle(HandlerInput input) {
            ExceptionEncounteredRequest req =
                    (ExceptionEncounteredRequest) input.getRequestEnvelope().getRequest();
            String errorInfo = req.getError() == null
                    ? "unknown"
                    : req.getError().getType() + ": " + req.getError().getMessage();
            String causeId = req.getCause() == null ? "" : req.getCause().getRequestId();
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-ALEXA-SYSTEM-ERR] causeRequestId={0} error={1}",
                    causeId, LogDiagnostics.truncate(errorInfo, 200));
            return input.getResponseBuilder().build();
        }
    }
}
