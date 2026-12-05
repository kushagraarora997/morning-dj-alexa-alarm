package com.morningdj.core.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.util.TrackTextNormalizer;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Rate-limited ({@code <= 1 req/sec}) MusicBrainz WS/2 {@link ReleaseVerifier} confirming
 * that discovered tracks belong to real discography releases rather than ephemeral uploads.
 */
public final class MusicBrainzClient implements ReleaseVerifier {

    private static final System.Logger LOGGER = System.getLogger(MusicBrainzClient.class.getName());
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final int MIN_MATCH_SCORE = 70;

    private final MusicBrainzConfig config;
    private final ResilientHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final RateLimiter rateLimiter;

    /**
     * Creates a client using a polite 1.1-second minimum request interval.
     */
    public MusicBrainzClient(
            MusicBrainzConfig config,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper
    ) {
        this(config, httpClient, objectMapper, RateLimiter.ofInterval(Duration.ofMillis(1100)));
    }

    /**
     * Creates a client with an injected {@link RateLimiter} for deterministic unit testing.
     */
    public MusicBrainzClient(
            MusicBrainzConfig config,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper,
            RateLimiter rateLimiter
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.rateLimiter = Objects.requireNonNull(rateLimiter, "rateLimiter must not be null");
    }

    @Override
    public boolean hasVerifiedRelease(String artist, String title) {
        if (artist == null || artist.isBlank() || title == null || title.isBlank()) {
            return false;
        }
        String query = "recording:\"" + sanitizeQueryTerm(title) + "\" AND artist:\"" + sanitizeQueryTerm(artist) + "\"";
        String base = config.baseUri().toString().replaceAll("/+$", "");
        URI uri = URI.create(base + "/ws/2/recording/?query=" + TrackTextNormalizer.urlEncode(query) + "&fmt=json&limit=3");

        try {
            rateLimiter.acquire();
            HttpResponseData response = httpClient.execute(HttpRequestData.get(
                    uri,
                    Map.of(
                            "User-Agent", config.userAgent(),
                            "Accept", "application/json"
                    ),
                    TIMEOUT
            ));
            if (!response.is2xx()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-MB-HTTP] status={0} artist={1} title={2} body={3}",
                        response.statusCode(), LogDiagnostics.truncate(artist, 60), LogDiagnostics.truncate(title, 60),
                        LogDiagnostics.truncate(response.body()));
                return false;
            }
            if (response.body().isBlank()) {
                return false;
            }
            JsonNode recordings = objectMapper.readTree(response.body()).path("recordings");
            if (!recordings.isArray()) {
                return false;
            }
            for (JsonNode rec : recordings) {
                int score = rec.path("score").asInt(0);
                JsonNode releases = rec.path("releases");
                if (score >= MIN_MATCH_SCORE && releases.isArray() && !releases.isEmpty()) {
                    return true;
                }
            }
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-MB-INTERRUPTED] artist={0} title={1}",
                    LogDiagnostics.truncate(artist, 60), LogDiagnostics.truncate(title, 60));
            return false;
        } catch (Exception ex) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-MB-IO] artist={0} title={1} err={2}",
                    LogDiagnostics.truncate(artist, 60), LogDiagnostics.truncate(title, 60), LogDiagnostics.describeException(ex));
            return false;
        }
    }

    private static String sanitizeQueryTerm(String raw) {
        return raw.replace("\\", " ")
                .replace("\"", " ")
                .trim();
    }
}
