package com.morningdj.alexa;

import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.dispatcher.request.handler.RequestHandler;
import com.amazon.ask.model.LaunchRequest;
import com.amazon.ask.model.Response;
import com.morningdj.alexa.MorningDjSkillService.VoicePlaybackResult;

import java.util.Objects;
import java.util.Optional;

import static com.amazon.ask.request.Predicates.requestType;

/**
 * Handles wake-up {@link LaunchRequest}s (manual invocation or morning Alexa Routine)
 * by emitting a morning greeting, Echo Show card, and {@code AudioPlayer.Play (REPLACE_ALL)}.
 */
public final class LaunchRequestHandler implements RequestHandler {

    private static final String CARD_TITLE = "Morning DJ";

    private final MorningDjSkillService service;

    /**
     * Creates a handler backed by {@link MorningDjSkillService}.
     */
    public LaunchRequestHandler(MorningDjSkillService service) {
        this.service = Objects.requireNonNull(service, "service must not be null");
    }

    @Override
    public boolean canHandle(HandlerInput input) {
        return input.matches(requestType(LaunchRequest.class));
    }

    @Override
    public Optional<Response> handle(HandlerInput input) {
        VoicePlaybackResult result = service.launchPlayback();
        return AudioDirectiveSupport.renderVoicePlayback(input, result, CARD_TITLE);
    }
}
