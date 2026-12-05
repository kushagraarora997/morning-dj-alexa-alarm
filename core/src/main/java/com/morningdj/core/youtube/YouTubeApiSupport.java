package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.util.LogDiagnostics;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Shared Bearer-authenticated JSON HTTP helper used by {@link YouTubeLibraryReader} and
 * {@link YouTubeHttpFeedbackWriter} so auth headers, automatic 401 token invalidation retry,
 * and clean error messages are handled in one place.
 */
final class YouTubeApiSupport {

    private static final System.Logger LOGGER = System.getLogger(YouTubeApiSupport.class.getName());
    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private final YouTubeOAuthClient oAuthClient;
    private final ResilientHttpClient httpClient;
    private final ObjectMapper objectMapper;

    YouTubeApiSupport(
            YouTubeOAuthClient oAuthClient,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper
    ) {
        this.oAuthClient = Objects.requireNonNull(oAuthClient, "oAuthClient must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    JsonNode getJson(URI uri) throws IOException {
        HttpResponseData response = executeWithTokenRefresh(token -> HttpRequestData.get(
                uri,
                Map.of("Authorization", "Bearer " + token, "Accept", "application/json"),
                TIMEOUT
        ));
        return parseResponseBody(response);
    }

    JsonNode postJson(URI uri, Object payload) throws IOException {
        String body = payload == null ? "" : objectMapper.writeValueAsString(payload);
        HttpResponseData response = executeWithTokenRefresh(token -> HttpRequestData.postJson(
                uri,
                body,
                Map.of("Authorization", "Bearer " + token),
                TIMEOUT
        ));
        return parseResponseBody(response);
    }

    void postEmpty(URI uri) throws IOException {
        executeWithTokenRefresh(token -> new HttpRequestData(
                uri,
                "POST",
                Map.of("Authorization", "Bearer " + token, "Accept", "application/json"),
                "",
                TIMEOUT
        ));
    }

    private HttpResponseData executeWithTokenRefresh(
            java.util.function.Function<String, HttpRequestData> requestFactory
    ) throws IOException {
        String token = oAuthClient.getAccessToken();
        HttpRequestData request = requestFactory.apply(token);
        String safeEndpoint = LogDiagnostics.sanitizeUri(request.uri());

        HttpResponseData response = httpClient.execute(request);
        if (response.statusCode() == 401) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-YT-401-RETRY] Refreshing Bearer token after 401 for {0} {1}",
                    request.method(), safeEndpoint);
            oAuthClient.invalidate();
            String freshToken = oAuthClient.getAccessToken();
            response = httpClient.execute(requestFactory.apply(freshToken));
        }
        if (!response.is2xx()) {
            ParsedApiError parsed = extractYouTubeError(response.body());
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-YT-API] method={0} endpoint={1} status={2} reason={3} detail={4}",
                    request.method(), safeEndpoint, response.statusCode(), parsed.reason(), parsed.detail());
            throw new YouTubeApiException(response.statusCode(), safeEndpoint, parsed.reason(), parsed.detail());
        }
        return response;
    }

    private ParsedApiError extractYouTubeError(String body) {
        if (body == null || body.isBlank()) {
            return new ParsedApiError("", "");
        }
        try {
            JsonNode errNode = objectMapper.readTree(body).path("error");
            String message = LogDiagnostics.truncate(errNode.path("message").asText(""));
            String reason = "";
            JsonNode errors = errNode.path("errors");
            if (errors.isArray() && !errors.isEmpty()) {
                reason = errors.get(0).path("reason").asText("");
            }
            if (reason.isBlank() && message.isBlank()) {
                return new ParsedApiError("", LogDiagnostics.truncate(body));
            }
            return new ParsedApiError(reason, message);
        } catch (Exception ignored) {
            return new ParsedApiError("", LogDiagnostics.truncate(body));
        }
    }

    private record ParsedApiError(String reason, String detail) {
    }

    private JsonNode parseResponseBody(HttpResponseData response) throws IOException {
        if (response.body().isBlank()) {
            return objectMapper.createObjectNode();
        }
        return objectMapper.readTree(response.body());
    }
}
