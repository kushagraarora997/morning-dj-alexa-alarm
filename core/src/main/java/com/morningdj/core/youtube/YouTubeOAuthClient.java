package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.util.TrackTextNormalizer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Instance-scoped OAuth 2.0 access token refresher for YouTube Data API v3.
 * Never caches tokens in static fields (safe for AWS Lambda SnapStart) and optionally notifies
 * via {@link NotificationSender} on {@code invalid_grant} / {@code 401} so 7-day Testing-mode
 * refresh expiry alerts the user promptly.
 */
public final class YouTubeOAuthClient {

    private static final System.Logger LOGGER = System.getLogger(YouTubeOAuthClient.class.getName());
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final Duration EXPIRY_SAFETY_MARGIN = Duration.ofSeconds(60);

    private record CachedToken(String value, Instant expiresAt) {
        boolean isValidAt(Instant now) {
            return value != null && !value.isBlank() && now.plus(EXPIRY_SAFETY_MARGIN).isBefore(expiresAt);
        }
    }

    private final YouTubeConfig config;
    private final ResilientHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Optional<NotificationSender> alertSender;

    private CachedToken cachedToken;

    /**
     * Creates a token client with optional operational alert notification support.
     */
    public YouTubeOAuthClient(
            YouTubeConfig config,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper,
            Clock clock,
            Optional<NotificationSender> alertSender
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.alertSender = Objects.requireNonNull(alertSender, "alertSender must not be null");
    }

    /**
     * Returns a valid Bearer access token, refreshing via Google OAuth 2.0 if absent or nearly expired.
     */
    public synchronized String getAccessToken() {
        Instant now = clock.instant();
        if (cachedToken != null && cachedToken.isValidAt(now)) {
            return cachedToken.value();
        }

        String formBody = "client_id=" + TrackTextNormalizer.urlEncode(config.clientId())
                + "&client_secret=" + TrackTextNormalizer.urlEncode(config.clientSecret())
                + "&refresh_token=" + TrackTextNormalizer.urlEncode(config.refreshToken())
                + "&grant_type=refresh_token";

        try {
            HttpResponseData response = httpClient.execute(
                    HttpRequestData.postForm(config.tokenUri(), formBody, TIMEOUT)
            );
            if (!response.is2xx()) {
                handleAuthFailure(response.statusCode(), response.body());
            }
            JsonNode root = objectMapper.readTree(response.body());
            String accessToken = root.path("access_token").asText("");
            long expiresInSeconds = Math.max(120L, root.path("expires_in").asLong(3600L));
            if (accessToken.isBlank()) {
                handleAuthFailure(response.statusCode(), "Missing access_token field");
            }
            cachedToken = new CachedToken(accessToken, now.plusSeconds(expiresInSeconds));
            return accessToken;
        } catch (YouTubeOAuthException ex) {
            throw ex;
        } catch (Exception ex) {
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-YT-AUTH-IO] tokenUri={0} err={1}",
                    LogDiagnostics.sanitizeUri(config.tokenUri()), LogDiagnostics.describeException(ex));
            throw new YouTubeOAuthException("Failed to refresh YouTube access token: " + LogDiagnostics.describeException(ex), ex);
        }
    }

    /**
     * Clears any cached access token (for example after an unexpected {@code 401}).
     */
    public synchronized void invalidate() {
        cachedToken = null;
    }

    private void handleAuthFailure(int statusCode, String body) {
        String errorCode = extractErrorCode(body);
        LOGGER.log(System.Logger.Level.ERROR,
                "[MDJ-YT-AUTH] status={0} error={1} body={2}",
                statusCode, errorCode.isEmpty() ? "<none>" : errorCode, LogDiagnostics.truncate(body));
        alertSender.ifPresent(sender -> sender.sendOperationalAlert(
                "YouTube OAuth Refresh Failed",
                "HTTP " + statusCode + (errorCode.isEmpty() ? "" : " (" + errorCode + ")")
                        + " — verify OAuth consent screen is in Production mode and refresh token is valid."
        ));
        throw new YouTubeOAuthException(
                "YouTube OAuth refresh failed with HTTP " + statusCode
                        + (errorCode.isEmpty() ? "" : " (" + errorCode + ")")
        );
    }

    private String extractErrorCode(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        try {
            return objectMapper.readTree(body).path("error").asText("");
        } catch (Exception ignored) {
            return "";
        }
    }
}
