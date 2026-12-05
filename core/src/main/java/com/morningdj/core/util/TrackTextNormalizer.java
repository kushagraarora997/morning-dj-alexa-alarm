package com.morningdj.core.util;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Shared text normalization, noise-tag stripping, and HTTPS URI helpers for catalog matching
 * across preview resolvers and YouTube track ingestion.
 */
public final class TrackTextNormalizer {

    private static final Pattern BRACKET_NOISE = Pattern.compile(
            "(?i)\\s*[\\[(][^\\])]*(official|video|audio|lyrics?|visualizer|4k|uhd|hd|hq|remaster(?:ed)?|live\\s+performance)[^\\])]*[\\])]"
    );
    private static final Pattern FEATURING_SUFFIX = Pattern.compile("(?i)\\s+(?:feat\\.?|ft\\.?)\\s+.*$");
    private static final Pattern NON_ALNUM_SPACE = Pattern.compile("[^\\p{L}\\p{Nd}]+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern COVER_OR_KARAOKE = Pattern.compile("(?i)\\b(karaoke|tribute\\s+band|in\\s+the\\s+style\\s+of)\\b");

    private TrackTextNormalizer() {
    }

    /**
     * Strips common video/upload noise suffixes like {@code [Official Audio]}, {@code (Lyrics)},
     * and {@code (Official Music Video)} while trimming extra whitespace.
     */
    public static String stripVideoNoise(String rawTitle) {
        if (rawTitle == null || rawTitle.isBlank()) {
            return "";
        }
        String cleaned = BRACKET_NOISE.matcher(rawTitle).replaceAll(" ");
        return WHITESPACE.matcher(cleaned).replaceAll(" ").trim();
    }

    /**
     * Parses a YouTube-style {@code "Artist - Title (Official Video)"} label into {@code [artist, title]}
     * when a {@code " - "} separator exists; otherwise uses {@code fallbackArtist} with cleaned title.
     */
    public static String[] splitArtistAndTitle(String rawVideoTitle, String fallbackArtist) {
        String cleaned = stripVideoNoise(rawVideoTitle);
        int sepIndex = cleaned.indexOf(" - ");
        if (sepIndex > 0 && sepIndex + 3 < cleaned.length()) {
            String artist = cleaned.substring(0, sepIndex).trim();
            String title = stripVideoNoise(cleaned.substring(sepIndex + 3));
            if (!artist.isBlank() && !title.isBlank()) {
                return new String[]{artist, title};
            }
        }
        String safeArtist = stripChannelNoise(fallbackArtist);
        return new String[]{safeArtist, cleaned};
    }

    /**
     * Cleans YouTube channel suffixes like {@code " - Topic"} or {@code "VEVO"}.
     */
    public static String stripChannelNoise(String rawChannel) {
        if (rawChannel == null || rawChannel.isBlank()) {
            return "";
        }
        String trimmed = rawChannel.trim();
        if (trimmed.endsWith(" - Topic")) {
            trimmed = trimmed.substring(0, trimmed.length() - " - Topic".length()).trim();
        }
        return WHITESPACE.matcher(trimmed).replaceAll(" ");
    }

    /**
     * Normalizes artist/title strings into lowercase alphanumeric tokens for fuzzy comparison.
     */
    public static String normalizeForComparison(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String stripped = FEATURING_SUFFIX.matcher(stripVideoNoise(raw)).replaceAll("");
        String alnum = NON_ALNUM_SPACE.matcher(stripped.toLowerCase(Locale.ROOT)).replaceAll(" ");
        return WHITESPACE.matcher(alnum).replaceAll(" ").trim();
    }

    /**
     * Scores how well a catalog candidate matches expected artist and title ({@code < 0} means rejected).
     */
    public static int scoreMatch(
            String expectedArtist,
            String expectedTitle,
            String candidateArtist,
            String candidateTitle
    ) {
        if (candidateTitle == null || candidateArtist == null) {
            return -1;
        }
        if (COVER_OR_KARAOKE.matcher(candidateTitle).find() && !COVER_OR_KARAOKE.matcher(expectedTitle).find()) {
            return -1;
        }
        String expTitle = normalizeForComparison(expectedTitle);
        String actTitle = normalizeForComparison(candidateTitle);
        String expArtist = normalizeForComparison(expectedArtist);
        String actArtist = normalizeForComparison(candidateArtist);

        if (expTitle.isEmpty() || actTitle.isEmpty() || expArtist.isEmpty() || actArtist.isEmpty()) {
            return -1;
        }

        boolean artistMatches = actArtist.equals(expArtist)
                || actArtist.contains(expArtist)
                || expArtist.contains(actArtist);
        boolean titleMatches = actTitle.equals(expTitle)
                || actTitle.contains(expTitle)
                || expTitle.contains(actTitle);

        if (!artistMatches || !titleMatches) {
            return -1;
        }

        int score = 10;
        if (actTitle.equals(expTitle)) {
            score += 50;
        }
        if (actArtist.equals(expArtist)) {
            score += 50;
        }
        return score;
    }

    /**
     * Parses a URL string only if it is a valid HTTPS URI with a non-blank host.
     */
    public static Optional<URI> parseHttpsUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return Optional.empty();
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank()) {
                return Optional.of(uri);
            }
            return Optional.empty();
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    /**
     * URL-encodes a query parameter using UTF-8.
     */
    public static String urlEncode(String raw) {
        return URLEncoder.encode(raw == null ? "" : raw, StandardCharsets.UTF_8);
    }
}
