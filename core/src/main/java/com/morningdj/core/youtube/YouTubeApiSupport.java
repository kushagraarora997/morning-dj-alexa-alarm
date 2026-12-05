package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;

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
        HttpResponseData response = httpClient.execute(requestFactory.apply(token));
        if (response.statusCode() == 401) {
            oAuthClient.invalidate();
            String freshToken = oAuthClient.getAccessToken();
            response = httpClient.execute(requestFactory.apply(freshToken));
        }
        if (!response.is2xx()) {
            throw new IOException("YouTube Data API returned HTTP " + response.statusCode());
        }
        return response;
    }

    private JsonNode parseResponseBody(HttpResponseData response) throws IOException {
        if (response.body().isBlank()) {
            return objectMapper.createObjectNode();
        }
        return objectMapper.readTree(response.body());
    }
}
