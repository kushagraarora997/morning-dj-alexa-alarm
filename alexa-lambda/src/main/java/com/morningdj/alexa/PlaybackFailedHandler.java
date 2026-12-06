package com.morningdj.alexa;

import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.dispatcher.request.handler.RequestHandler;
import com.amazon.ask.model.Response;
import com.amazon.ask.model.interfaces.audioplayer.PlaybackFailedRequest;
import com.morningdj.alexa.MorningDjSkillService.VoicePlaybackResult;

import java.util.Objects;
import java.util.Optional;

import static com.amazon.ask.request.Predicates.requestType;

/**
 * Handles {@link PlaybackFailedRequest} by switching smoothly to comfort fallback {@code BACKUP_3}
 * with an on-demand refreshed preview URL.
 */
public final class PlaybackFailedHandler implements RequestHandler {

    private static final String CARD_TITLE = "Morning DJ — Backup Track";

    private final MorningDjSkillService service;

    /**
     * Creates a handler backed by {@link MorningDjSkillService}.
     */
    public PlaybackFailedHandler(MorningDjSkillService service) {
        this.service = Objects.requireNonNull(service, "service must not be null");
    }

    @Override
    public boolean canHandle(HandlerInput input) {
        return input.matches(requestType(PlaybackFailedRequest.class));
    }

    @Override
    public Optional<Response> handle(HandlerInput input) {
        PlaybackFailedRequest request = (PlaybackFailedRequest) input.getRequestEnvelope().getRequest();
        String errorDetail = request.getError() != null
                ? request.getError().getType() + ": " + request.getError().getMessage()
                : "unknown";
        VoicePlaybackResult result = service.handlePlaybackFailed(request.getToken(), errorDetail);
        return AudioDirectiveSupport.renderVoicePlayback(input, result, CARD_TITLE);
    }
}
