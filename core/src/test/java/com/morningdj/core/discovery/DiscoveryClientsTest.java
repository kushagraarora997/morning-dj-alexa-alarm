package com.morningdj.core.discovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.MorningMood;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.http.RetryPolicy;
import com.morningdj.core.port.MusicDiscoveryProvider.DiscoveryCandidate;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscoveryClientsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void lastFmDiscoversSimilarFallsBackToTopTracksAndEnrichesListeners() {
        ResilientHttpClient http = new ResilientHttpClient(req -> {
            String uri = req.uri().toString();
            if (uri.contains("method=track.getSimilar") && uri.contains("track=Khudi")) {
                return new HttpResponseData(200, Map.of(), "{\"similartracks\":{\"track\":[]}}");
            }
            if (uri.contains("method=artist.getTopTracks")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "toptracks": {
                            "track": [
                              {"name": "Khudi", "artist": {"name": "The Local Train"}},
                              {"name": "Choo Lo", "artist": {"name": "The Local Train"}}
                            ]
                          }
                        }
                        """);
            }
            if (uri.contains("method=track.getInfo") && uri.contains("Choo+Lo")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "track": {
                            "listeners": "125000",
                            "album": {"title": "Aalas Ka Pedh"},
                            "toptags": {"tag": [{"name": "favorites"}, {"name": "hindi indie"}]}
                          }
                        }
                        """);
            }
            return new HttpResponseData(404, Map.of(), "{}");
        }, noSleepPolicy());

        LastFmDiscoveryClient client = new LastFmDiscoveryClient(LastFmConfig.of("test-key"), http, MAPPER);
        TrackCandidate seed = TrackCandidate.of(
                "Khudi",
                "The Local Train",
                "Vaaqif",
                "hindi-rock",
                "YT likes",
                PreviewReference.of(PreviewProvider.ITUNES, "102", "https://audio-ssl.itunes.apple.com/102.m4a"),
                "yt-102"
        );

        List<DiscoveryCandidate> discovered = client.discoverCandidates(List.of(seed), MorningMood.WEEKDAY_UPBEAT, 5);
        assertEquals(1, discovered.size());
        DiscoveryCandidate cand = discovered.get(0);
        assertEquals("Choo Lo", cand.title());
        assertEquals("The Local Train", cand.artist());
        assertEquals("Aalas Ka Pedh", cand.album());
        assertEquals("hindi indie", cand.genreCluster());
        assertEquals(125_000L, cand.listenerCount());
    }

    @Test
    void musicBrainzRespectsUserAgentRateLimiterAndVerifiesReleases() {
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<HttpRequestData> capturedRequest = new AtomicReference<>();
        List<Duration> waits = new ArrayList<>();
        AtomicReference<Instant> clockTime = new AtomicReference<>(Instant.parse("2026-12-05T02:00:00Z"));
        Clock advancingClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return clockTime.get();
            }
        };

        RateLimiter limiter = new RateLimiter(Duration.ofSeconds(1), advancingClock, d -> {
            waits.add(d);
            clockTime.set(clockTime.get().plus(d));
        });

        ResilientHttpClient http = new ResilientHttpClient(req -> {
            capturedRequest.set(req);
            int n = requests.incrementAndGet();
            if (n == 1) {
                return new HttpResponseData(200, Map.of(), """
                        {"recordings":[{"score":95,"releases":[{"id":"rel-1","title":"Aalas Ka Pedh"}]}]}
                        """);
            }
            return new HttpResponseData(200, Map.of(), """
                    {"recordings":[{"score":50,"releases":[]}]}
                    """);
        }, noSleepPolicy());

        MusicBrainzClient mb = new MusicBrainzClient(MusicBrainzConfig.defaults(), http, MAPPER, limiter);

        assertTrue(mb.hasVerifiedRelease("The Local Train", "Choo Lo"));
        assertTrue(capturedRequest.get().headers().get("User-Agent").startsWith("MorningDJ/"));

        assertFalse(mb.hasVerifiedRelease("Fake Artist", "Nonexistent Track"));
        assertEquals(List.of(Duration.ofSeconds(1)), waits);
    }

    private static RetryPolicy noSleepPolicy() {
        return new RetryPolicy(1, Duration.ZERO, Duration.ZERO, d -> {});
    }
}
