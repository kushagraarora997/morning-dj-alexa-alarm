package com.morningdj.alexa;

import com.amazon.ask.dispatcher.exception.ExceptionHandler;
import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.model.Response;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.util.TextEscapers;

import java.util.Optional;

/**
 * Catch-all ASK exception handler logging concise failure context and returning a calm spoken fallback.
 */
public final class MorningDjExceptionHandler implements ExceptionHandler {

    private static final System.Logger LOGGER = System.getLogger(MorningDjExceptionHandler.class.getName());

    @Override
    public boolean canHandle(HandlerInput input, Throwable throwable) {
        return true;
    }

    @Override
    public Optional<Response> handle(HandlerInput input, Throwable throwable) {
        String requestType = (input != null && input.getRequestEnvelope() != null
                && input.getRequestEnvelope().getRequest() != null)
                ? input.getRequestEnvelope().getRequest().getType()
                : "unknown";
        LOGGER.log(System.Logger.Level.ERROR,
                "[MDJ-ALEXA-UNHANDLED] requestType={0} err={1}",
                requestType, LogDiagnostics.describeException(throwable));
        return input.getResponseBuilder()
                .withSpeech("<speak>"
                        + TextEscapers.escapeSsml("Sorry, Morning DJ hit an unexpected error. Please try again.")
                        + "</speak>")
                .withShouldEndSession(true)
                .build();
    }
}
