package com.morningdj.alexa;

import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.dispatcher.request.handler.RequestHandler;
import com.amazon.ask.model.Response;
import com.morningdj.alexa.MorningDjSkillService.SaveVoiceResult;

import java.util.Objects;
import java.util.Optional;

import static com.amazon.ask.request.Predicates.intentName;

/**
 * Handles {@code SaveSongIntent} ("save this song" / "I like this song"), idempotently liking
 * and adding the active track to the user's YouTube Music discography and notifying Telegram.
 */
public final class SaveSongHandler implements RequestHandler {

    private static final String CARD_TITLE = "Saved to YouTube Music";

    private final MorningDjSkillService service;

    /**
     * Creates a handler backed by {@link MorningDjSkillService}.
     */
    public SaveSongHandler(MorningDjSkillService service) {
        this.service = Objects.requireNonNull(service, "service must not be null");
    }

    @Override
    public boolean canHandle(HandlerInput input) {
        return input.matches(intentName("SaveSongIntent"));
    }

    @Override
    public Optional<Response> handle(HandlerInput input) {
        SaveVoiceResult result = service.saveActiveSong();
        return AudioDirectiveSupport.buildSpeechKeepAudio(
                input,
                result.speechText(),
                CARD_TITLE,
                result.cardTrack()
        );
    }
}
