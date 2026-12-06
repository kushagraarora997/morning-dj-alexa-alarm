package com.morningdj.alexa;

import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.dispatcher.request.handler.RequestHandler;
import com.amazon.ask.model.Response;
import com.morningdj.alexa.MorningDjSkillService.VoicePlaybackResult;

import java.util.Objects;
import java.util.Optional;

import static com.amazon.ask.request.Predicates.intentName;

/**
 * Handles {@code AMAZON.NextIntent} and custom {@code ChangeSongIntent} by skipping the current
 * slot and immediately streaming the different-vibe backup track.
 */
public final class NextOrChangeSongHandler implements RequestHandler {

    private static final String CARD_TITLE = "Morning DJ — Switched Vibe";

    private final MorningDjSkillService service;

    /**
     * Creates a handler backed by {@link MorningDjSkillService}.
     */
    public NextOrChangeSongHandler(MorningDjSkillService service) {
        this.service = Objects.requireNonNull(service, "service must not be null");
    }

    @Override
    public boolean canHandle(HandlerInput input) {
        return input.matches(intentName("AMAZON.NextIntent").or(intentName("ChangeSongIntent")));
    }

    @Override
    public Optional<Response> handle(HandlerInput input) {
        VoicePlaybackResult result = service.skipToNextSong();
        return AudioDirectiveSupport.renderVoicePlayback(input, result, CARD_TITLE);
    }
}
