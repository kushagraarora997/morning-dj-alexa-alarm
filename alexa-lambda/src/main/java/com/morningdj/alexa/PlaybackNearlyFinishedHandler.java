package com.morningdj.alexa;

import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.dispatcher.request.handler.RequestHandler;
import com.amazon.ask.model.Response;
import com.amazon.ask.model.interfaces.audioplayer.PlaybackNearlyFinishedRequest;
import com.morningdj.core.state.PlaybackDecision;
import com.morningdj.core.state.PlaybackDecision.EnqueueLoop;

import java.util.Objects;
import java.util.Optional;

import static com.amazon.ask.request.Predicates.requestType;

/**
 * Handles {@link PlaybackNearlyFinishedRequest} to loop the 30-second official preview 2x–3x.
 * Per the Alexa {@code AudioPlayer} contract, responses emit ONLY an {@code ENQUEUE} directive
 * (no {@code outputSpeech} and no cards) or an empty response once max loops are reached.
 */
public final class PlaybackNearlyFinishedHandler implements RequestHandler {

    private static final System.Logger LOGGER = System.getLogger(PlaybackNearlyFinishedHandler.class.getName());

    private final MorningDjSkillService service;

    /**
     * Creates a handler backed by {@link MorningDjSkillService}.
     */
    public PlaybackNearlyFinishedHandler(MorningDjSkillService service) {
        this.service = Objects.requireNonNull(service, "service must not be null");
    }

    @Override
    public boolean canHandle(HandlerInput input) {
        return input.matches(requestType(PlaybackNearlyFinishedRequest.class));
    }

    @Override
    public Optional<Response> handle(HandlerInput input) {
        PlaybackNearlyFinishedRequest request =
                (PlaybackNearlyFinishedRequest) input.getRequestEnvelope().getRequest();
        PlaybackDecision decision = service.onPlaybackNearlyFinished(request.getToken());
        if (decision instanceof EnqueueLoop enqueue) {
            return AudioDirectiveSupport.buildEnqueueLoop(input, enqueue);
        }
        LOGGER.log(System.Logger.Level.DEBUG,
                "[MDJ-ALEXA-LOOP-STOP] NearlyFinished stopped enqueueing decision={0}",
                decision.getClass().getSimpleName());
        return input.getResponseBuilder().build();
    }
}
