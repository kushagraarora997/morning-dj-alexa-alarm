package com.morningdj.core.notify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.http.RetryPolicy;
import com.morningdj.core.port.NotificationSender.NotificationResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TelegramNotificationSenderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TelegramConfig CONFIG = new TelegramConfig(
            "12345:TEST_TOKEN",
            "987654321",
            URI.create("https://telegram.example.test")
    );

    @Test
    void formatsApprovedHtmlTemplateEscapingSpecialCharactersAndWatchLink() throws Exception {
        AtomicReference<HttpRequestData> capturedRequest = new AtomicReference<>();
        ResilientHttpClient httpClient = new ResilientHttpClient(request -> {
            capturedRequest.set(request);
            return new HttpResponseData(200, Map.of(), "{\"ok\":true}");
        }, noSleepPolicy());

        TelegramNotificationSender sender = new TelegramNotificationSender(CONFIG, httpClient, MAPPER);
        TrackCandidate track = TrackCandidate.of(
                "Rock & Roll <Live>",
                "Artist & Friends",
                "Live '26",
                "Indie & Blues",
                "High-energy opener > 90s vibes",
                PreviewReference.of(PreviewProvider.ITUNES, "555", "https://audio-ssl.itunes.apple.com/555.m4a"),
                "dQw4w9WgXcQ"
        );

        NotificationResult result = sender.sendSavedSong(
                track,
                "Alexa Morning Discography",
                track.youtubeVideoId()
        );

        assertTrue(result.delivered());
        assertEquals(200, result.statusCode());

        HttpRequestData request = capturedRequest.get();
        assertEquals("POST", request.method());
        assertEquals(URI.create("https://telegram.example.test/bot12345:TEST_TOKEN/sendMessage"), request.uri());

        JsonNode payload = MAPPER.readTree(request.body());
        assertEquals("987654321", payload.get("chat_id").asText());
        assertEquals("HTML", payload.get("parse_mode").asText());

        String text = payload.get("text").asText();
        assertTrue(text.contains("<b>Track:</b> Rock &amp; Roll &lt;Live&gt;"));
        assertTrue(text.contains("<b>Artist:</b> Artist &amp; Friends"));
        assertTrue(text.contains("<b>Vibe / Genre:</b> Indie &amp; Blues"));
        assertTrue(text.contains("<b>Picked Because:</b> High-energy opener &gt; 90s vibes"));
        assertTrue(text.contains("<i>Alexa Morning Discography</i>"));
        assertTrue(text.contains("https://music.youtube.com/watch?v=dQw4w9WgXcQ"));
    }

    @Test
    void fallsBackToSearchLinkWhenVideoIdIsAbsent() throws Exception {
        AtomicReference<HttpRequestData> capturedRequest = new AtomicReference<>();
        ResilientHttpClient httpClient = new ResilientHttpClient(request -> {
            capturedRequest.set(request);
            return new HttpResponseData(200, Map.of(), "{\"ok\":true}");
        }, noSleepPolicy());

        TelegramNotificationSender sender = new TelegramNotificationSender(CONFIG, httpClient, MAPPER);
        TrackCandidate track = TrackCandidate.of(
                "Khudi",
                "The Local Train",
                "Vaaqif",
                "hindi-indie-rock",
                "Different mood switch",
                PreviewReference.of(PreviewProvider.ITUNES, "102", "https://audio-ssl.itunes.apple.com/102.m4a"),
                null
        );

        NotificationResult result = sender.sendSavedSong(track, "Alexa Morning Discography", Optional.empty());
        assertTrue(result.delivered());

        JsonNode payload = MAPPER.readTree(capturedRequest.get().body());
        String text = payload.get("text").asText();
        assertTrue(text.contains("https://music.youtube.com/search?q=The+Local+Train+Khudi"));
    }

    @Test
    void returnsFailureGracefullyOnNon2xxOrNetworkErrorWithoutThrowing() {
        ResilientHttpClient badStatusClient = new ResilientHttpClient(
                request -> new HttpResponseData(400, Map.of(), "{\"ok\":false,\"description\":\"Bad Request\"}"),
                noSleepPolicy()
        );
        TelegramNotificationSender senderBadStatus = new TelegramNotificationSender(CONFIG, badStatusClient, MAPPER);

        TrackCandidate track = TrackCandidate.of(
                "Midnight City",
                "M83",
                "Hurry Up",
                "synth-pop",
                "Opener",
                PreviewReference.of(PreviewProvider.ITUNES, "101", "https://audio-ssl.itunes.apple.com/101.m4a"),
                "yt-101"
        );

        NotificationResult badResult = senderBadStatus.sendSavedSong(track, "Alexa Morning Discography", Optional.empty());
        assertFalse(badResult.delivered());
        assertEquals(400, badResult.statusCode());

        ResilientHttpClient ioErrorClient = new ResilientHttpClient(
                request -> {
                    throw new IOException("network unreachable");
                },
                noSleepPolicy()
        );
        TelegramNotificationSender senderIoError = new TelegramNotificationSender(CONFIG, ioErrorClient, MAPPER);

        NotificationResult ioResult = senderIoError.sendOperationalAlert("OAuth Refresh Failed", "Token <expired> & needs re-auth");
        assertFalse(ioResult.delivered());
        assertEquals(0, ioResult.statusCode());
    }

    @Test
    void validatesTelegramConfigFromEnvironmentMap() {
        TelegramConfig loaded = TelegramConfig.fromMap(Map.of(
                TelegramConfig.ENV_BOT_TOKEN, "bot-abc",
                TelegramConfig.ENV_CHAT_ID, "chat-123"
        ));
        assertEquals("bot-abc", loaded.botToken());
        assertEquals("chat-123", loaded.chatId());
        assertEquals(TelegramConfig.DEFAULT_BASE_URI, loaded.baseUri());

        assertThrows(IllegalArgumentException.class, () -> TelegramConfig.fromMap(Map.of()));
    }

    private static RetryPolicy noSleepPolicy() {
        return new RetryPolicy(2, Duration.ZERO, Duration.ZERO, d -> {});
    }
}
