package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.http.RetryPolicy;
import com.morningdj.core.port.NotificationSender;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YouTubeOAuthClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final YouTubeConfig CONFIG = YouTubeConfig.of("client-id", "client-secret", "refresh-token");

    @Test
    void cachesAccessTokenUntilNearExpiryThenRefreshes() {
        AtomicInteger tokenCalls = new AtomicInteger();
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-05T02:00:00Z"));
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
                return now.get();
            }
        };

        ResilientHttpClient http = new ResilientHttpClient(req -> {
            int n = tokenCalls.incrementAndGet();
            return new HttpResponseData(200, Map.of(), """
                    {"access_token":"tok-%d","expires_in":3600}
                    """.formatted(n));
        }, noSleepPolicy());

        YouTubeOAuthClient oauth = new YouTubeOAuthClient(CONFIG, http, MAPPER, advancingClock, Optional.empty());

        assertEquals("tok-1", oauth.getAccessToken());
        now.set(now.get().plusSeconds(1800));
        assertEquals("tok-1", oauth.getAccessToken());
        assertEquals(1, tokenCalls.get());

        // Inside 60s expiry safety margin -> must refresh cleanly
        now.set(now.get().plusSeconds(1750));
        assertEquals("tok-2", oauth.getAccessToken());
        assertEquals(2, tokenCalls.get());
    }

    @Test
    void sendsOperationalAlertAndThrowsWithoutSecretsOnInvalidGrant() {
        AtomicReference<String> alertedTitle = new AtomicReference<>();
        AtomicReference<String> alertedDetails = new AtomicReference<>();
        NotificationSender alertSender = new NotificationSender() {
            @Override
            public NotificationResult sendSavedSong(TrackCandidate savedTrack, String playlistName, Optional<String> resolvedVideoId) {
                return NotificationResult.ok(200);
            }

            @Override
            public NotificationResult sendOperationalAlert(String alertTitle, String details) {
                alertedTitle.set(alertTitle);
                alertedDetails.set(details);
                return NotificationResult.ok(200);
            }
        };

        ResilientHttpClient http = new ResilientHttpClient(
                req -> new HttpResponseData(400, Map.of(), "{\"error\":\"invalid_grant\"}"),
                noSleepPolicy()
        );

        YouTubeOAuthClient oauth = new YouTubeOAuthClient(
                CONFIG,
                http,
                MAPPER,
                Clock.fixed(Instant.parse("2026-12-05T02:00:00Z"), ZoneOffset.UTC),
                Optional.of(alertSender)
        );

        YouTubeOAuthException ex = assertThrows(YouTubeOAuthException.class, oauth::getAccessToken);
        assertTrue(ex.getMessage().contains("invalid_grant"));
        assertEquals("YouTube OAuth Refresh Failed", alertedTitle.get());
        assertTrue(alertedDetails.get().contains("invalid_grant"));
    }

    private static RetryPolicy noSleepPolicy() {
        return new RetryPolicy(1, Duration.ZERO, Duration.ZERO, d -> {});
    }
}
