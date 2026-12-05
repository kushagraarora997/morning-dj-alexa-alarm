package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.port.TrackHistoryRepository;
import com.morningdj.core.port.YouTubeFeedbackWriter;
import com.morningdj.core.util.TrackTextNormalizer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Official YouTube Data API v3 implementation of {@link YouTubeFeedbackWriter}.
 * Reuses pre-resolved or DynamoDB-cached video IDs first to preserve the 100-unit {@code search.list}
 * quota, likes videos via {@code videos.rate}, and inserts tracks into {@code Alexa Morning Discography}
 * (auto-creating the private playlist once if absent).
 */
public final class YouTubeHttpFeedbackWriter implements YouTubeFeedbackWriter {

    private final YouTubeConfig config;
    private final YouTubeApiSupport apiSupport;
    private final Optional<TrackHistoryRepository> historyRepository;

    /**
     * Creates a feedback writer backed by YouTube Data API v3 and optional cached-ID lookup.
     */
    public YouTubeHttpFeedbackWriter(
            YouTubeConfig config,
            YouTubeOAuthClient oAuthClient,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper,
            Optional<TrackHistoryRepository> historyRepository
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.apiSupport = new YouTubeApiSupport(oAuthClient, httpClient, objectMapper);
        this.historyRepository = Objects.requireNonNull(historyRepository, "historyRepository must not be null");
    }

    @Override
    public Optional<String> resolveVideoId(TrackCandidate track) {
        Objects.requireNonNull(track, "track must not be null");
        if (track.youtubeVideoId().isPresent()) {
            return track.youtubeVideoId();
        }
        Optional<String> cached = historyRepository.flatMap(repo -> repo.findCachedYoutubeVideoId(track.trackKey()));
        if (cached.isPresent()) {
            return cached;
        }

        String query = track.artist() + " " + track.title();
        URI searchUri = URI.create(config.apiBaseUri()
                + "/search?part=snippet&type=video&videoCategoryId=" + YouTubeLibraryReader.MUSIC_CATEGORY_ID
                + "&maxResults=3&q=" + TrackTextNormalizer.urlEncode(query));

        try {
            JsonNode items = apiSupport.getJson(searchUri).path("items");
            if (!items.isArray() || items.isEmpty()) {
                return Optional.empty();
            }
            for (JsonNode item : items) {
                String id = item.path("id").path("videoId").asText("");
                if (!id.isBlank()) {
                    return Optional.of(id);
                }
            }
            return Optional.empty();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed resolving YouTube video ID for " + track.trackKey(), ex);
        }
    }

    @Override
    public void likeVideo(String videoId) {
        if (videoId == null || videoId.isBlank()) {
            throw new IllegalArgumentException("videoId must not be blank");
        }
        URI rateUri = URI.create(config.apiBaseUri()
                + "/videos/rate?id=" + TrackTextNormalizer.urlEncode(videoId.trim()) + "&rating=like");
        try {
            apiSupport.postEmpty(rateUri);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed liking YouTube video " + videoId, ex);
        }
    }

    @Override
    public void addToPlaylist(String videoId, String playlistName) {
        if (videoId == null || videoId.isBlank()) {
            throw new IllegalArgumentException("videoId must not be blank");
        }
        String resolvedName = (playlistName == null || playlistName.isBlank())
                ? config.targetPlaylistName()
                : playlistName.trim();

        try {
            String playlistId = findOrCreatePlaylist(resolvedName);
            URI insertUri = URI.create(config.apiBaseUri() + "/playlistItems?part=snippet");

            Map<String, Object> resourceId = new LinkedHashMap<>();
            resourceId.put("kind", "youtube#video");
            resourceId.put("videoId", videoId.trim());

            Map<String, Object> snippet = new LinkedHashMap<>();
            snippet.put("playlistId", playlistId);
            snippet.put("resourceId", resourceId);

            apiSupport.postJson(insertUri, Map.of("snippet", snippet));
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed adding video " + videoId + " to playlist " + resolvedName, ex);
        }
    }

    private String findOrCreatePlaylist(String playlistName) throws IOException {
        URI listUri = URI.create(config.apiBaseUri() + "/playlists?part=snippet&mine=true&maxResults=50");
        JsonNode items = apiSupport.getJson(listUri).path("items");
        if (items.isArray()) {
            for (JsonNode pl : items) {
                String title = pl.path("snippet").path("title").asText("");
                String id = pl.path("id").asText("");
                if (!id.isBlank() && playlistName.equalsIgnoreCase(title.trim())) {
                    return id;
                }
            }
        }

        URI createUri = URI.create(config.apiBaseUri() + "/playlists?part=snippet,status");
        Map<String, Object> body = Map.of(
                "snippet", Map.of("title", playlistName),
                "status", Map.of("privacyStatus", "private")
        );
        JsonNode created = apiSupport.postJson(createUri, body);
        String createdId = created.path("id").asText("");
        if (createdId.isBlank()) {
            throw new IOException("YouTube playlist creation returned missing id for " + playlistName);
        }
        return createdId;
    }
}
