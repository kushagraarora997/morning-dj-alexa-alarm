package com.morningdj.core.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.MorningMood;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.port.MusicDiscoveryProvider;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.util.TrackTextNormalizer;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * {@link MusicDiscoveryProvider} powered by Last.fm ({@code track.getSimilar},
 * {@code artist.getTopTracks} fallback, and {@code track.getInfo} enrichment for real human
 * listener counts and genre clusters).
 */
public final class LastFmDiscoveryClient implements MusicDiscoveryProvider {

    private static final System.Logger LOGGER = System.getLogger(LastFmDiscoveryClient.class.getName());
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final int MAX_SEEDS = 5;

    private final LastFmConfig config;
    private final ResilientHttpClient httpClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates a client with explicit Last.fm config, HTTP client, and JSON mapper.
     */
    public LastFmDiscoveryClient(
            LastFmConfig config,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public List<DiscoveryCandidate> discoverCandidates(
            List<TrackCandidate> seedTracks,
            MorningMood mood,
            int limit
    ) {
        Objects.requireNonNull(seedTracks, "seedTracks must not be null");
        Objects.requireNonNull(mood, "mood must not be null");
        if (seedTracks.isEmpty() || limit <= 0) {
            return List.of();
        }

        Set<String> seedKeys = new LinkedHashSet<>();
        for (TrackCandidate seed : seedTracks) {
            seedKeys.add(seed.trackKey());
        }

        Map<String, DiscoveryCandidate> collected = new LinkedHashMap<>();
        int seedsProcessed = 0;
        for (TrackCandidate seed : seedTracks) {
            if (seedsProcessed >= MAX_SEEDS || collected.size() >= limit) {
                break;
            }
            seedsProcessed++;
            int perSeedLimit = Math.min(limit, 8);
            List<JsonNode> rawSimilar = fetchSimilarTracks(seed.artist(), seed.title(), perSeedLimit);
            if (rawSimilar.isEmpty()) {
                rawSimilar = fetchArtistTopTracks(seed.artist(), perSeedLimit);
            }

            String seedDescription = seed.title() + " by " + seed.artist();
            for (JsonNode item : rawSimilar) {
                if (collected.size() >= limit) {
                    break;
                }
                String candTitle = TrackTextNormalizer.stripVideoNoise(item.path("name").asText(""));
                String candArtist = TrackTextNormalizer.stripChannelNoise(item.path("artist").path("name").asText(""));
                if (candTitle.isBlank() || candArtist.isBlank()) {
                    continue;
                }
                String key = TrackCandidate.normalizeKey(candArtist, candTitle);
                if (seedKeys.contains(key) || collected.containsKey(key)) {
                    continue;
                }

                long inlineListeners = Math.max(
                        parseLongSafe(item.path("listeners").asText("0")),
                        parseLongSafe(item.path("playcount").asText("0"))
                );
                TrackInfo info = fetchTrackInfo(candArtist, candTitle, seed.genreCluster(), mood);
                collected.put(key, new DiscoveryCandidate(
                        candTitle,
                        candArtist,
                        info.album(),
                        info.genreCluster(),
                        "Similar to " + seedDescription + " (" + mood.name().toLowerCase(Locale.ROOT).replace('_', ' ') + ")",
                        Math.max(inlineListeners, info.listeners()),
                        "lastfm"
                ));
            }
        }
        return new ArrayList<>(collected.values());
    }

    private List<JsonNode> fetchSimilarTracks(String artist, String title, int limit) {
        URI uri = buildMethodUri(
                "track.getSimilar",
                "&artist=" + TrackTextNormalizer.urlEncode(artist)
                        + "&track=" + TrackTextNormalizer.urlEncode(title)
                        + "&autocorrect=1&limit=" + limit
        );
        return fetchJson(uri, "track.getSimilar")
                .map(root -> toNodeList(root.path("similartracks").path("track")))
                .orElse(List.of());
    }

    private List<JsonNode> fetchArtistTopTracks(String artist, int limit) {
        URI uri = buildMethodUri(
                "artist.getTopTracks",
                "&artist=" + TrackTextNormalizer.urlEncode(artist)
                        + "&autocorrect=1&limit=" + limit
        );
        return fetchJson(uri, "artist.getTopTracks")
                .map(root -> toNodeList(root.path("toptracks").path("track")))
                .orElse(List.of());
    }

    private TrackInfo fetchTrackInfo(String artist, String title, String fallbackGenre, MorningMood mood) {
        URI uri = buildMethodUri(
                "track.getInfo",
                "&artist=" + TrackTextNormalizer.urlEncode(artist)
                        + "&track=" + TrackTextNormalizer.urlEncode(title)
                        + "&autocorrect=1"
        );
        Optional<JsonNode> root = fetchJson(uri, "track.getInfo");
        if (root.isEmpty()) {
            return new TrackInfo("", fallbackGenre, 0L);
        }
        JsonNode trackNode = root.get().path("track");
        long listeners = parseLongSafe(trackNode.path("listeners").asText("0"));
        String album = trackNode.path("album").path("title").asText("");
        String genre = extractTopTag(trackNode.path("toptags").path("tag"), fallbackGenre, mood);
        return new TrackInfo(album, genre, listeners);
    }

    private URI buildMethodUri(String method, String extraQueryParams) {
        String base = config.baseUri().toString().replaceAll("/+$", "");
        return URI.create(base + "/?method=" + method + extraQueryParams
                + "&api_key=" + TrackTextNormalizer.urlEncode(config.apiKey())
                + "&format=json");
    }

    private Optional<JsonNode> fetchJson(URI uri, String apiMethod) {
        try {
            HttpResponseData response = httpClient.execute(
                    HttpRequestData.get(uri, Map.of("Accept", "application/json"), TIMEOUT)
            );
            if (!response.is2xx()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-LASTFM-HTTP] method={0} status={1} uri={2} body={3}",
                        apiMethod, response.statusCode(), LogDiagnostics.sanitizeUri(uri), LogDiagnostics.truncate(response.body()));
                return Optional.empty();
            }
            if (response.body().isBlank()) {
                return Optional.empty();
            }
            JsonNode root = objectMapper.readTree(response.body());
            if (root.has("error")) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-LASTFM-API] method={0} error={1} message={2}",
                        apiMethod, root.path("error").asInt(), LogDiagnostics.truncate(root.path("message").asText("")));
                return Optional.empty();
            }
            return Optional.of(root);
        } catch (Exception ex) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-LASTFM-IO] method={0} err={1}",
                    apiMethod, LogDiagnostics.describeException(ex));
            return Optional.empty();
        }
    }

    private static List<JsonNode> toNodeList(JsonNode arrayOrObject) {
        List<JsonNode> list = new ArrayList<>();
        if (arrayOrObject.isArray()) {
            arrayOrObject.forEach(list::add);
        } else if (arrayOrObject.isObject()) {
            list.add(arrayOrObject);
        }
        return list;
    }

    private static String extractTopTag(JsonNode tagsNode, String fallbackGenre, MorningMood mood) {
        for (JsonNode tag : toNodeList(tagsNode)) {
            String name = tag.path("name").asText("").trim().toLowerCase(Locale.ROOT);
            if (!name.isBlank() && !"favorites".equals(name) && !"loved".equals(name)) {
                return name;
            }
        }
        if (fallbackGenre != null && !fallbackGenre.isBlank()) {
            return fallbackGenre;
        }
        return mood == MorningMood.WEEKEND_CHILL ? "chill" : "upbeat";
    }

    private static long parseLongSafe(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private record TrackInfo(String album, String genreCluster, long listeners) {
    }
}
