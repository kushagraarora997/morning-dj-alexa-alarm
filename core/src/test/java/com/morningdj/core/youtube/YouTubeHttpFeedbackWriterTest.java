package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.http.RetryPolicy;
import com.morningdj.core.port.TrackHistoryRepository;
import org.junit.jupiter.api.Test;

import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YouTubeHttpFeedbackWriterTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final YouTubeConfig CONFIG = YouTubeConfig.of("cid", "csec", "rtok");

    @Test
    void resolvesFromTrackOrCacheBeforeCallingSearchAndExecutesLikeAndPlaylistInsert() throws Exception {
        List<String> requestedUrls = new ArrayList<>();
        AtomicReference<String> playlistInsertBody = new AtomicReference<>();

        ResilientHttpClient http = new ResilientHttpClient(req -> {
            String uri = req.uri().toString();
            requestedUrls.add(req.method() + " " + uri);
            if (uri.contains("oauth2.googleapis.com/token")) {
                return new HttpResponseData(200, Map.of(), "{\"access_token\":\"tok\",\"expires_in\":3600}");
            }
            if (uri.contains("/search?")) {
                return new HttpResponseData(200, Map.of(), "{\"items\":[{\"id\":{\"videoId\":\"yt-searched-99\"}}]}");
            }
            if (uri.contains("/videos/rate?")) {
                return new HttpResponseData(204, Map.of(), "");
            }
            if ("GET".equals(req.method()) && uri.contains("/playlists?")) {
                // Playlist absent initially -> verifies auto-creation flow!
                return new HttpResponseData(200, Map.of(), "{\"items\":[]}");
            }
            if ("POST".equals(req.method()) && uri.contains("/playlists?")) {
                return new HttpResponseData(200, Map.of(), "{\"id\":\"PL-NEW-DISC\"}");
            }
            if ("POST".equals(req.method()) && uri.contains("/playlistItems?")) {
                playlistInsertBody.set(req.body());
                return new HttpResponseData(200, Map.of(), "{\"id\":\"item-1\"}");
            }
            return new HttpResponseData(404, Map.of(), "{}");
        }, noSleepPolicy());

        TrackHistoryRepository historyWithOneCached = new TrackHistoryRepository() {
            @Override
            public Set<String> findExcludedTrackKeys(Instant cooldownCutoff) {
                return Set.of();
            }

            @Override
            public Optional<String> findCachedYoutubeVideoId(String trackKey) {
                return trackKey.equals("the local train::khudi") ? Optional.of("yt-cached-khudi") : Optional.empty();
            }

            @Override
            public void recordOutcome(TrackCandidate t, FeedbackAction a, Instant o, Optional<String> v) {
            }
        };

        YouTubeOAuthClient oauth = new YouTubeOAuthClient(
                CONFIG,
                http,
                MAPPER,
                Clock.fixed(Instant.parse("2026-12-05T02:00:00Z"), ZoneOffset.UTC),
                Optional.empty()
        );
        YouTubeHttpFeedbackWriter writer = new YouTubeHttpFeedbackWriter(
                CONFIG,
                oauth,
                http,
                MAPPER,
                Optional.of(historyWithOneCached)
        );

        TrackCandidate cachedInRepo = TrackCandidate.of(
                "Khudi",
                "The Local Train",
                "Vaaqif",
                "hindi-indie-rock",
                "Opener",
                PreviewReference.of(PreviewProvider.ITUNES, "102", "https://audio-ssl.itunes.apple.com/102.m4a"),
                null
        );
        assertEquals(Optional.of("yt-cached-khudi"), writer.resolveVideoId(cachedInRepo));
        assertFalse(requestedUrls.stream().anyMatch(u -> u.contains("/search?")));

        TrackCandidate uncached = TrackCandidate.of(
                "Midnight City",
                "M83",
                "Hurry Up",
                "synth-pop",
                "Opener",
                PreviewReference.of(PreviewProvider.ITUNES, "101", "https://audio-ssl.itunes.apple.com/101.m4a"),
                null
        );
        String resolvedId = writer.resolveVideoId(uncached).orElseThrow();
        assertEquals("yt-searched-99", resolvedId);

        writer.likeVideo(resolvedId);
        writer.addToPlaylist(resolvedId, "Alexa Morning Discography");

        JsonNode inserted = MAPPER.readTree(playlistInsertBody.get());
        assertEquals("PL-NEW-DISC", inserted.path("snippet").path("playlistId").asText());
        assertEquals("yt-searched-99", inserted.path("snippet").path("resourceId").path("videoId").asText());
    }

    @Test
    void surfacesStructuredYouTubeApiReasonAndEndpointOnNon2xxErrors() {
        ResilientHttpClient http = new ResilientHttpClient(req -> {
            if (req.uri().toString().contains("oauth2.googleapis.com/token")) {
                return new HttpResponseData(200, Map.of(), "{\"access_token\":\"tok\",\"expires_in\":3600}");
            }
            return new HttpResponseData(403, Map.of(), """
                    {
                      "error": {
                        "code": 403,
                        "message": "The request cannot be completed because you have exceeded your quota.",
                        "errors": [{"reason": "quotaExceeded"}]
                      }
                    }
                    """);
        }, noSleepPolicy());

        YouTubeOAuthClient oauth = new YouTubeOAuthClient(
                CONFIG,
                http,
                MAPPER,
                Clock.fixed(Instant.parse("2026-12-05T02:00:00Z"), ZoneOffset.UTC),
                Optional.empty()
        );
        YouTubeHttpFeedbackWriter writer = new YouTubeHttpFeedbackWriter(
                CONFIG,
                oauth,
                http,
                MAPPER,
                Optional.empty()
        );

        UncheckedIOException thrown = assertThrows(UncheckedIOException.class, () -> writer.likeVideo("vid-123"));
        YouTubeApiException apiEx = assertInstanceOf(YouTubeApiException.class, thrown.getCause());
        assertEquals(403, apiEx.statusCode());
        assertEquals("quotaExceeded", apiEx.apiReason());
        assertTrue(apiEx.endpointPath().contains("/videos/rate"));
    }

    private static RetryPolicy noSleepPolicy() {
        return new RetryPolicy(1, Duration.ZERO, Duration.ZERO, d -> {});
    }
}
