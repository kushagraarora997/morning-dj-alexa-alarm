package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.util.TrackTextNormalizer;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Official YouTube Data API v3 taste reader.
 * Reads liked items ({@code LL} filtered strictly to {@code categoryId == "10"} via batched
 * {@code videos.list} calls) and explicit playlists, stripping YouTube upload noise into clean
 * {@link ParsedTrack} records.
 */
public final class YouTubeLibraryReader {

    /**
     * Music category ID defined by YouTube Data API v3 ({@code videoCategoryId=10}).
     */
    public static final String MUSIC_CATEGORY_ID = "10";
    private static final int VIDEOS_BATCH_SIZE = 50;

    /**
     * Clean track parsed from an official YouTube Music / YouTube liked list or playlist.
     */
    public record ParsedTrack(
            String videoId,
            String artist,
            String title,
            String sourcePlaylistTitle
    ) {
        public String normalizedKey() {
            return TrackCandidate.normalizeKey(artist, title);
        }
    }

    private final YouTubeConfig config;
    private final YouTubeApiSupport apiSupport;

    /**
     * Creates a library reader using shared OAuth and resilient HTTP dependencies.
     */
    public YouTubeLibraryReader(
            YouTubeConfig config,
            YouTubeOAuthClient oAuthClient,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.apiSupport = new YouTubeApiSupport(oAuthClient, httpClient, objectMapper);
    }

    /**
     * Reads cleaned music tracks from the user's {@code LL} Likes playlist (requiring
     * {@code categoryId == "10"}) and explicit user playlists, deduplicated by canonical key.
     */
    public List<ParsedTrack> readTasteSeedTracks(int maxLikedItems, int maxPlaylists, int maxPerPlaylist)
            throws IOException {
        Map<String, ParsedTrack> deduplicated = new LinkedHashMap<>();

        if (maxLikedItems > 0) {
            for (ParsedTrack liked : fetchLikedMusicTracks(maxLikedItems)) {
                deduplicated.putIfAbsent(liked.normalizedKey(), liked);
            }
        }
        if (maxPlaylists > 0 && maxPerPlaylist > 0) {
            for (ParsedTrack playlistTrack : fetchPlaylistTracks(maxPlaylists, maxPerPlaylist)) {
                deduplicated.putIfAbsent(playlistTrack.normalizedKey(), playlistTrack);
            }
        }
        return new ArrayList<>(deduplicated.values());
    }

    /**
     * Fetches up to {@code maxItems} liked videos from {@code LL} and filters strictly to
     * {@link #MUSIC_CATEGORY_ID} ({@code "10"}) via batched {@code videos.list} calls.
     */
    public List<ParsedTrack> fetchLikedMusicTracks(int maxItems) throws IOException {
        Optional<String> likesPlaylistId = fetchLikesPlaylistId();
        if (likesPlaylistId.isEmpty() || maxItems <= 0) {
            return List.of();
        }
        List<RawPlaylistItem> items = fetchPlaylistItems(likesPlaylistId.get(), maxItems);
        if (items.isEmpty()) {
            return List.of();
        }

        List<String> videoIds = items.stream().map(RawPlaylistItem::videoId).toList();
        Map<String, JsonNode> musicVideosById = fetchMusicVideoDetails(videoIds);

        List<ParsedTrack> tracks = new ArrayList<>();
        for (RawPlaylistItem item : items) {
            JsonNode snippet = musicVideosById.get(item.videoId());
            if (snippet == null) {
                continue;
            }
            ParsedTrack parsed = parseTrack(
                    item.videoId(),
                    snippet.path("title").asText(item.rawTitle()),
                    snippet.path("channelTitle").asText(item.channelTitle()),
                    "Liked Music"
            );
            if (parsed != null) {
                tracks.add(parsed);
            }
        }
        return tracks;
    }

    /**
     * Fetches tracks from explicit user playlists ({@code playlists.list} -> {@code playlistItems.list}).
     */
    public List<ParsedTrack> fetchPlaylistTracks(int maxPlaylists, int maxItemsPerPlaylist) throws IOException {
        if (maxPlaylists <= 0 || maxItemsPerPlaylist <= 0) {
            return List.of();
        }
        URI playlistsUri = URI.create(
                config.apiBaseUri() + "/playlists?part=snippet&mine=true&maxResults=" + Math.min(50, maxPlaylists)
        );
        JsonNode root = apiSupport.getJson(playlistsUri);
        JsonNode playlists = root.path("items");
        if (!playlists.isArray()) {
            return List.of();
        }

        List<ParsedTrack> collected = new ArrayList<>();
        for (JsonNode pl : playlists) {
            String playlistId = pl.path("id").asText("");
            String playlistTitle = pl.path("snippet").path("title").asText("Playlist");
            if (playlistId.isBlank()) {
                continue;
            }
            for (RawPlaylistItem item : fetchPlaylistItems(playlistId, maxItemsPerPlaylist)) {
                ParsedTrack parsed = parseTrack(item.videoId(), item.rawTitle(), item.channelTitle(), playlistTitle);
                if (parsed != null) {
                    collected.add(parsed);
                }
            }
        }
        return collected;
    }

    private Optional<String> fetchLikesPlaylistId() throws IOException {
        URI uri = URI.create(config.apiBaseUri() + "/channels?part=contentDetails&mine=true");
        JsonNode items = apiSupport.getJson(uri).path("items");
        if (!items.isArray() || items.isEmpty()) {
            return Optional.empty();
        }
        String likesId = items.get(0)
                .path("contentDetails")
                .path("relatedPlaylists")
                .path("likes")
                .asText("");
        return likesId.isBlank() ? Optional.empty() : Optional.of(likesId);
    }

    private List<RawPlaylistItem> fetchPlaylistItems(String playlistId, int maxItems) throws IOException {
        URI uri = URI.create(config.apiBaseUri()
                + "/playlistItems?part=snippet,contentDetails&playlistId="
                + TrackTextNormalizer.urlEncode(playlistId)
                + "&maxResults=" + Math.min(50, maxItems));
        JsonNode items = apiSupport.getJson(uri).path("items");
        if (!items.isArray()) {
            return List.of();
        }
        List<RawPlaylistItem> result = new ArrayList<>();
        Set<String> seenVideoIds = new LinkedHashSet<>();
        for (JsonNode item : items) {
            String videoId = item.path("contentDetails").path("videoId").asText("");
            if (videoId.isBlank()) {
                videoId = item.path("snippet").path("resourceId").path("videoId").asText("");
            }
            String title = item.path("snippet").path("title").asText("");
            String ownerChannel = item.path("snippet").path("videoOwnerChannelTitle").asText(
                    item.path("snippet").path("channelTitle").asText("")
            );
            if (!videoId.isBlank() && !title.isBlank() && seenVideoIds.add(videoId)) {
                result.add(new RawPlaylistItem(videoId, title, ownerChannel));
            }
        }
        return result;
    }

    private Map<String, JsonNode> fetchMusicVideoDetails(List<String> videoIds) throws IOException {
        Map<String, JsonNode> musicById = new LinkedHashMap<>();
        for (int start = 0; start < videoIds.size(); start += VIDEOS_BATCH_SIZE) {
            int end = Math.min(videoIds.size(), start + VIDEOS_BATCH_SIZE);
            String joinedIds = String.join(",", videoIds.subList(start, end));
            URI uri = URI.create(config.apiBaseUri()
                    + "/videos?part=snippet&id=" + TrackTextNormalizer.urlEncode(joinedIds));
            JsonNode items = apiSupport.getJson(uri).path("items");
            if (!items.isArray()) {
                continue;
            }
            for (JsonNode video : items) {
                String id = video.path("id").asText("");
                JsonNode snippet = video.path("snippet");
                if (!id.isBlank() && MUSIC_CATEGORY_ID.equals(snippet.path("categoryId").asText(""))) {
                    musicById.put(id, snippet);
                }
            }
        }
        return musicById;
    }

    private static ParsedTrack parseTrack(
            String videoId,
            String rawTitle,
            String channelTitle,
            String sourcePlaylist
    ) {
        if ("Private video".equalsIgnoreCase(rawTitle) || "Deleted video".equalsIgnoreCase(rawTitle)) {
            return null;
        }
        String[] split = TrackTextNormalizer.splitArtistAndTitle(rawTitle, channelTitle);
        String artist = split[0];
        String title = split[1];
        if (artist.isBlank() || title.isBlank()) {
            return null;
        }
        return new ParsedTrack(videoId, artist, title, sourcePlaylist);
    }

    private record RawPlaylistItem(String videoId, String rawTitle, String channelTitle) {
    }
}
