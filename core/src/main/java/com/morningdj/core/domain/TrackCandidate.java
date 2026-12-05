package com.morningdj.core.domain;

import com.morningdj.core.util.TrackTextNormalizer;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable verified real-artist track candidate included in a daily morning slate.
 */
public record TrackCandidate(
        String trackKey,
        String title,
        String artist,
        String album,
        String genreCluster,
        String reasonSummary,
        PreviewReference preview,
        Optional<String> youtubeVideoId
) {
    /**
     * Validates mandatory track metadata and normalizes optional fields and canonical track key.
     */
    public TrackCandidate {
        title = requireNonBlank(title, "title");
        artist = requireNonBlank(artist, "artist");
        album = album == null ? "" : album.trim();
        genreCluster = requireNonBlank(genreCluster, "genreCluster");
        reasonSummary = reasonSummary == null ? "" : reasonSummary.trim();
        Objects.requireNonNull(preview, "preview must not be null");
        trackKey = (trackKey == null || trackKey.isBlank())
                ? normalizeKey(artist, title)
                : trackKey.trim().toLowerCase(Locale.ROOT);
        youtubeVideoId = (youtubeVideoId == null)
                ? Optional.empty()
                : youtubeVideoId.map(String::trim).filter(id -> !id.isEmpty());
    }

    /**
     * Creates a candidate computing the canonical {@code trackKey} automatically.
     */
    public static TrackCandidate of(
            String title,
            String artist,
            String album,
            String genreCluster,
            String reasonSummary,
            PreviewReference preview,
            String youtubeVideoId
    ) {
        return new TrackCandidate(
                normalizeKey(artist, title),
                title,
                artist,
                album,
                genreCluster,
                reasonSummary,
                preview,
                Optional.ofNullable(youtubeVideoId)
        );
    }

    /**
     * Builds a canonical artist+title key used for history deduplication and cooldown matching.
     */
    public static String normalizeKey(String artist, String title) {
        String normArtist = normalizeSegment(requireNonBlank(artist, "artist"));
        String normTitle = normalizeSegment(requireNonBlank(title, "title"));
        return normArtist + "::" + normTitle;
    }

    /**
     * Returns a copy with an updated pre-resolved YouTube video ID.
     */
    public TrackCandidate withYoutubeVideoId(String videoId) {
        return new TrackCandidate(
                trackKey,
                title,
                artist,
                album,
                genreCluster,
                reasonSummary,
                preview,
                Optional.ofNullable(videoId)
        );
    }

    /**
     * Returns a copy with a refreshed preview reference.
     */
    public TrackCandidate withPreview(PreviewReference updatedPreview) {
        return new TrackCandidate(
                trackKey,
                title,
                artist,
                album,
                genreCluster,
                reasonSummary,
                updatedPreview,
                youtubeVideoId
        );
    }

    private static String normalizeSegment(String raw) {
        String canonical = TrackTextNormalizer.normalizeForComparison(raw);
        if (!canonical.isEmpty()) {
            return canonical;
        }
        return raw.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
