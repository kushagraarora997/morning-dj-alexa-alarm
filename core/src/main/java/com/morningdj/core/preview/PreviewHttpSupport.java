package com.morningdj.core.preview;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.util.TrackTextNormalizer;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Shared JSON GET and candidate-scoring helper used by catalog preview resolvers to degrade
 * gracefully on HTTP/parse faults and eliminate matching-loop duplication.
 */
final class PreviewHttpSupport {

    private static final System.Logger LOGGER = System.getLogger(PreviewHttpSupport.class.getName());
    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private final ResilientHttpClient httpClient;
    private final ObjectMapper objectMapper;

    PreviewHttpSupport(ResilientHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    Optional<JsonNode> fetchJson(URI uri, String providerLabel) {
        try {
            HttpResponseData response = httpClient.execute(
                    HttpRequestData.get(uri, Map.of("Accept", "application/json"), TIMEOUT)
            );
            if (!response.is2xx()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-PREVIEW-HTTP] provider={0} status={1} uri={2} body={3}",
                        providerLabel, response.statusCode(), LogDiagnostics.sanitizeUri(uri), LogDiagnostics.truncate(response.body()));
                return Optional.empty();
            }
            if (response.body().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readTree(response.body()));
        } catch (Exception ex) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-PREVIEW-IO] provider={0} uri={1} err={2}",
                    providerLabel, LogDiagnostics.sanitizeUri(uri), LogDiagnostics.describeException(ex));
            return Optional.empty();
        }
    }

    Optional<PreviewReference> selectBestMatch(
            JsonNode arrayNode,
            String expectedArtist,
            String expectedTitle,
            Function<JsonNode, String> artistExtractor,
            Function<JsonNode, String> titleExtractor,
            Function<JsonNode, Optional<PreviewReference>> previewExtractor
    ) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return Optional.empty();
        }
        PreviewReference bestMatch = null;
        int bestScore = -1;
        for (JsonNode item : arrayNode) {
            Optional<PreviewReference> candidate = previewExtractor.apply(item);
            if (candidate.isEmpty()) {
                continue;
            }
            int score = TrackTextNormalizer.scoreMatch(
                    expectedArtist,
                    expectedTitle,
                    artistExtractor.apply(item),
                    titleExtractor.apply(item)
            );
            if (score > bestScore) {
                bestScore = score;
                bestMatch = candidate.get();
            }
        }
        return Optional.ofNullable(bestMatch);
    }
}
