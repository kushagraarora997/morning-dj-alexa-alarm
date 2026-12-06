package com.morningdj.alexa;

import com.amazon.ask.dispatcher.request.handler.HandlerInput;
import com.amazon.ask.model.Response;
import com.amazon.ask.model.interfaces.audioplayer.AudioItem;
import com.amazon.ask.model.interfaces.audioplayer.AudioItemMetadata;
import com.amazon.ask.model.interfaces.audioplayer.PlayBehavior;
import com.amazon.ask.model.interfaces.audioplayer.PlayDirective;
import com.amazon.ask.model.interfaces.audioplayer.StopDirective;
import com.amazon.ask.model.interfaces.audioplayer.Stream;
import com.amazon.ask.model.interfaces.display.Image;
import com.amazon.ask.model.interfaces.display.ImageInstance;
import com.amazon.ask.response.ResponseBuilder;
import com.morningdj.alexa.MorningDjSkillService.VoicePlaybackResult;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.state.PlaybackDecision.EnqueueLoop;
import com.morningdj.core.state.PlaybackDecision.PlayTrack;
import com.morningdj.core.util.TextEscapers;

import java.util.Optional;

/**
 * Shared ASK SDK v2 response builder utilities ensuring consistent SSML escaping,
 * Echo Show {@code StandardCard} / {@code AudioItemMetadata} rendering, and strict
 * directive-only responses on {@code PlaybackNearlyFinished}.
 */
final class AudioDirectiveSupport {

    private AudioDirectiveSupport() {
    }

    /**
     * Renders a voice transition into {@code AudioPlayer.Play (REPLACE_ALL)} or {@code AudioPlayer.Stop}.
     */
    static Optional<Response> renderVoicePlayback(
            HandlerInput input,
            VoicePlaybackResult result,
            String cardTitle
    ) {
        if (result.decision() instanceof PlayTrack play) {
            return buildPlayReplaceAll(input, result.speechText(), play, cardTitle);
        }
        return buildStop(input, Optional.of(result.speechText()), cardTitle, result.speechText());
    }

    /**
     * Emits speech, optional Echo Show card, and {@code AudioPlayer.Play (REPLACE_ALL)} ending the voice session.
     */
    static Optional<Response> buildPlayReplaceAll(
            HandlerInput input,
            String speechText,
            PlayTrack playTrack,
            String cardTitle
    ) {
        TrackCandidate track = playTrack.track();
        PlayDirective directive = PlayDirective.builder()
                .withPlayBehavior(PlayBehavior.REPLACE_ALL)
                .withAudioItem(buildAudioItem(
                        track,
                        track.preview().previewUrl().toString(),
                        playTrack.token().encode(),
                        null
                ))
                .build();

        ResponseBuilder builder = input.getResponseBuilder()
                .withSpeech(wrapSsml(speechText))
                .addDirective(directive)
                .withShouldEndSession(true);

        attachTrackCard(builder, cardTitle, track);
        return builder.build();
    }

    /**
     * Emits a strictly directive-only {@code AudioPlayer.Play (ENQUEUE)} response (no speech or card allowed
     * by the Alexa {@code PlaybackNearlyFinished} contract).
     */
    static Optional<Response> buildEnqueueLoop(HandlerInput input, EnqueueLoop enqueue) {
        TrackCandidate track = enqueue.track();
        PlayDirective directive = PlayDirective.builder()
                .withPlayBehavior(PlayBehavior.ENQUEUE)
                .withAudioItem(buildAudioItem(
                        track,
                        track.preview().previewUrl().toString(),
                        enqueue.nextToken().encode(),
                        enqueue.expectedPreviousToken().encode()
                ))
                .build();

        return input.getResponseBuilder()
                .addDirective(directive)
                .build();
    }

    /**
     * Emits {@code AudioPlayer.Stop} with optional spoken goodbye / card.
     */
    static Optional<Response> buildStop(
            HandlerInput input,
            Optional<String> speechText,
            String cardTitle,
            String cardBody
    ) {
        ResponseBuilder builder = input.getResponseBuilder()
                .addDirective(StopDirective.builder().build())
                .withShouldEndSession(true);
        speechText.ifPresent(text -> builder.withSpeech(wrapSsml(text)));
        if (cardTitle != null && cardBody != null && !cardBody.isBlank()) {
            builder.withSimpleCard(cardTitle, cardBody);
        }
        return builder.build();
    }

    /**
     * Speaks a concise confirmation without sending {@code AudioPlayer.Stop} or {@code REPLACE_ALL},
     * allowing background {@code AudioPlayer} streaming to continue cleanly after speech completes.
     */
    static Optional<Response> buildSpeechKeepAudio(
            HandlerInput input,
            String speechText,
            String cardTitle,
            Optional<TrackCandidate> trackForCard
    ) {
        ResponseBuilder builder = input.getResponseBuilder()
                .withSpeech(wrapSsml(speechText))
                .withShouldEndSession(true);
        trackForCard.ifPresent(track -> attachTrackCard(builder, cardTitle, track));
        return builder.build();
    }

    private static AudioItem buildAudioItem(
            TrackCandidate track,
            String streamUrl,
            String token,
            String expectedPreviousToken
    ) {
        Stream.Builder streamBuilder = Stream.builder()
                .withUrl(streamUrl)
                .withToken(token)
                .withOffsetInMilliseconds(0L);
        if (expectedPreviousToken != null && !expectedPreviousToken.isBlank()) {
            streamBuilder.withExpectedPreviousToken(expectedPreviousToken);
        }

        AudioItemMetadata.Builder metadataBuilder = AudioItemMetadata.builder()
                .withTitle(track.title())
                .withSubtitle(track.artist());
        track.preview().artworkUrl().ifPresent(artUri -> metadataBuilder.withArt(
                Image.builder()
                        .addSourcesItem(ImageInstance.builder().withUrl(artUri.toString()).build())
                        .build()
        ));

        return AudioItem.builder()
                .withStream(streamBuilder.build())
                .withMetadata(metadataBuilder.build())
                .build();
    }

    private static void attachTrackCard(ResponseBuilder builder, String cardTitle, TrackCandidate track) {
        StringBuilder body = new StringBuilder()
                .append(track.title())
                .append(" — ")
                .append(track.artist());
        if (!track.genreCluster().isBlank()) {
            body.append("\nVibe: ").append(track.genreCluster());
        }
        if (!track.reasonSummary().isBlank()) {
            body.append("\n").append(track.reasonSummary());
        }

        if (track.preview().artworkUrl().isPresent()) {
            String art = track.preview().artworkUrl().get().toString();
            com.amazon.ask.model.ui.Image cardImage = com.amazon.ask.model.ui.Image.builder()
                    .withSmallImageUrl(art)
                    .withLargeImageUrl(art)
                    .build();
            builder.withStandardCard(cardTitle, body.toString(), cardImage);
        } else {
            builder.withSimpleCard(cardTitle, body.toString());
        }
    }

    private static String wrapSsml(String rawSpeech) {
        return "<speak>" + TextEscapers.escapeSsml(rawSpeech) + "</speak>";
    }
}
