package com.morningdj.core.preview;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.http.RetryPolicy;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviewResolverTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void returnsHttpsPreviewFromItunesIgnoringKaraokeAndHttpUrls() {
        ResilientHttpClient http = new ResilientHttpClient(req -> {
            String uri = req.uri().toString();
            if (uri.contains("itunes.apple.com/search")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "results": [
                            {
                              "trackId": 1,
                              "artistName": "Studio Band",
                              "trackName": "Midnight City (Karaoke Version)",
                              "previewUrl": "https://audio-ssl.itunes.apple.com/karaoke.m4a"
                            },
                            {
                              "trackId": 2,
                              "artistName": "M83",
                              "trackName": "Midnight City",
                              "previewUrl": "http://insecure.itunes.apple.com/preview.m4a"
                            },
                            {
                              "trackId": 101,
                              "artistName": "M83",
                              "trackName": "Midnight City",
                              "previewUrl": "https://audio-ssl.itunes.apple.com/101.m4a",
                              "artworkUrl100": "https://is1-ssl.mzstatic.com/art101.jpg"
                            }
                          ]
                        }
                        """);
            }
            return new HttpResponseData(404, Map.of(), "{}");
        }, noSleepPolicy());

        ChainedPreviewResolver resolver = ChainedPreviewResolver.ofDefaults(http, MAPPER);
        PreviewReference resolved = resolver.resolvePreview("M83", "Midnight City").orElseThrow();

        assertEquals(PreviewProvider.ITUNES, resolved.provider());
        assertEquals("101", resolved.trackId());
        assertEquals(URI.create("https://audio-ssl.itunes.apple.com/101.m4a"), resolved.previewUrl());
        assertEquals(URI.create("https://is1-ssl.mzstatic.com/art101.jpg"), resolved.artworkUrl().orElseThrow());
    }

    @Test
    void fallsBackToDeezerWhenItunesHasNoPlayableResult() {
        ResilientHttpClient http = new ResilientHttpClient(req -> {
            String uri = req.uri().toString();
            if (uri.contains("itunes.apple.com")) {
                return new HttpResponseData(200, Map.of(), "{\"results\":[]}");
            }
            if (uri.contains("api.deezer.com/search")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "data": [
                            {
                              "id": 9001,
                              "title": "Khudi",
                              "preview": "https://cdns-preview-9.dzcdn.net/9001.mp3",
                              "artist": {"name": "The Local Train"},
                              "album": {"cover_big": "https://e-cdns-images.dzcdn.net/cover9001.jpg"}
                            }
                          ]
                        }
                        """);
            }
            return new HttpResponseData(404, Map.of(), "{}");
        }, noSleepPolicy());

        ChainedPreviewResolver resolver = ChainedPreviewResolver.ofDefaults(http, MAPPER);
        PreviewReference resolved = resolver.resolvePreview("The Local Train", "Khudi").orElseThrow();

        assertEquals(PreviewProvider.DEEZER, resolved.provider());
        assertEquals("9001", resolved.trackId());
        assertEquals(URI.create("https://cdns-preview-9.dzcdn.net/9001.mp3"), resolved.previewUrl());
    }

    @Test
    void returnsEmptyWhenBothItunesAndDeezerFailOrLackHttpsPreviews() {
        ResilientHttpClient http = new ResilientHttpClient(req -> {
            if (req.uri().toString().contains("itunes.apple.com")) {
                return new HttpResponseData(500, Map.of(), "error");
            }
            return new HttpResponseData(200, Map.of(), "{\"data\":[{\"id\":1,\"title\":\"Song\",\"artist\":{\"name\":\"Artist\"},\"preview\":\"\"}]}");
        }, noSleepPolicy());

        ChainedPreviewResolver resolver = ChainedPreviewResolver.ofDefaults(http, MAPPER);
        assertTrue(resolver.resolvePreview("Artist", "Song").isEmpty());
    }

    @Test
    void refreshesSignedDeezerAndItunesUrlsByStableTrackId() {
        ResilientHttpClient http = new ResilientHttpClient(req -> {
            String uri = req.uri().toString();
            if (uri.contains("itunes.apple.com/lookup?id=101")) {
                return new HttpResponseData(200, Map.of(), """
                        {"results":[{"trackId":101,"previewUrl":"https://audio-ssl.itunes.apple.com/fresh-101.m4a"}]}
                        """);
            }
            if (uri.contains("api.deezer.com/track/9001")) {
                return new HttpResponseData(200, Map.of(), """
                        {"id":9001,"preview":"https://cdns-preview-1.dzcdn.net/refreshed.mp3?hdnea=fresh"}
                        """);
            }
            return new HttpResponseData(404, Map.of(), "{}");
        }, noSleepPolicy());

        ChainedPreviewResolver resolver = ChainedPreviewResolver.ofDefaults(http, MAPPER);

        PreviewReference staleItunes = PreviewReference.of(PreviewProvider.ITUNES, "101", "https://audio-ssl.itunes.apple.com/old.m4a");
        PreviewReference freshItunes = resolver.refreshPreview(staleItunes).orElseThrow();
        assertEquals(URI.create("https://audio-ssl.itunes.apple.com/fresh-101.m4a"), freshItunes.previewUrl());

        PreviewReference staleDeezer = PreviewReference.of(PreviewProvider.DEEZER, "9001", "https://cdns-preview-9.dzcdn.net/9001.mp3?hdnea=expired");
        Optional<PreviewReference> freshDeezer = resolver.refreshPreview(staleDeezer);
        assertEquals(URI.create("https://cdns-preview-1.dzcdn.net/refreshed.mp3?hdnea=fresh"), freshDeezer.orElseThrow().previewUrl());
    }

    private static RetryPolicy noSleepPolicy() {
        return new RetryPolicy(1, Duration.ZERO, Duration.ZERO, d -> {});
    }
}
