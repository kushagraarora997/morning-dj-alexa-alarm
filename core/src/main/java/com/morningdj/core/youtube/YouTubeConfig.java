package com.morningdj.core.youtube;

import java.net.URI;
import java.util.Map;
import java.util.Objects;

/**
 * Configuration for official YouTube Data API v3 OAuth 2.0 credentials and playlist target.
 */
public record YouTubeConfig(
        String clientId,
        String clientSecret,
        String refreshToken,
        String targetPlaylistName,
        URI apiBaseUri,
        URI tokenUri
) {
    /**
     * Official Google YouTube Data API v3 root URI.
     */
    public static final URI DEFAULT_API_BASE_URI = URI.create("https://www.googleapis.com/youtube/v3");

    /**
     * Official Google OAuth 2.0 token endpoint URI.
     */
    public static final URI DEFAULT_TOKEN_URI = URI.create("https://oauth2.googleapis.com/token");

    /**
     * Default YouTube Music destination playlist name for voice-saved morning songs.
     */
    public static final String DEFAULT_PLAYLIST_NAME = "Alexa Morning Discography";

    public static final String ENV_CLIENT_ID = "YOUTUBE_CLIENT_ID";
    public static final String ENV_CLIENT_SECRET = "YOUTUBE_CLIENT_SECRET";
    public static final String ENV_REFRESH_TOKEN = "YOUTUBE_REFRESH_TOKEN";
    public static final String ENV_PLAYLIST_NAME = "YOUTUBE_PLAYLIST_NAME";

    /**
     * Validates non-blank OAuth credentials and applies defaults for optional fields.
     */
    public YouTubeConfig {
        clientId = requireNonBlank(clientId, "clientId");
        clientSecret = requireNonBlank(clientSecret, "clientSecret");
        refreshToken = requireNonBlank(refreshToken, "refreshToken");
        targetPlaylistName = (targetPlaylistName == null || targetPlaylistName.isBlank())
                ? DEFAULT_PLAYLIST_NAME
                : targetPlaylistName.trim();
        apiBaseUri = validateUri(apiBaseUri == null ? DEFAULT_API_BASE_URI : apiBaseUri, "apiBaseUri");
        tokenUri = validateUri(tokenUri == null ? DEFAULT_TOKEN_URI : tokenUri, "tokenUri");
    }

    /**
     * Builds config targeting official Google endpoints with {@link #DEFAULT_PLAYLIST_NAME}.
     */
    public static YouTubeConfig of(String clientId, String clientSecret, String refreshToken) {
        return new YouTubeConfig(
                clientId,
                clientSecret,
                refreshToken,
                DEFAULT_PLAYLIST_NAME,
                DEFAULT_API_BASE_URI,
                DEFAULT_TOKEN_URI
        );
    }

    /**
     * Loads config from an environment map (testable alternative to {@link System#getenv()}).
     */
    public static YouTubeConfig fromMap(Map<String, String> env) {
        Objects.requireNonNull(env, "env must not be null");
        return new YouTubeConfig(
                env.get(ENV_CLIENT_ID),
                env.get(ENV_CLIENT_SECRET),
                env.get(ENV_REFRESH_TOKEN),
                env.getOrDefault(ENV_PLAYLIST_NAME, DEFAULT_PLAYLIST_NAME),
                DEFAULT_API_BASE_URI,
                DEFAULT_TOKEN_URI
        );
    }

    private static String requireNonBlank(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return raw.trim();
    }

    private static URI validateUri(URI uri, String field) {
        if (uri.getScheme() == null || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException(field + " must have valid scheme and host");
        }
        return URI.create(uri.toString().replaceAll("/+$", ""));
    }
}
