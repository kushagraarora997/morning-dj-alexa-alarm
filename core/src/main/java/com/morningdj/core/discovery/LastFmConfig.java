package com.morningdj.core.discovery;

import java.net.URI;
import java.util.Map;
import java.util.Objects;

/**
 * Configuration for Last.fm Web Services API loaded from environment variables or SSM.
 */
public record LastFmConfig(String apiKey, URI baseUri) {

    /**
     * Official Last.fm 2.0 REST root URI.
     */
    public static final URI DEFAULT_BASE_URI = URI.create("https://ws.audioscrobbler.com/2.0/");

    /**
     * Environment variable holding the free Last.fm API key.
     */
    public static final String ENV_API_KEY = "LASTFM_API_KEY";

    /**
     * Validates non-blank API key and valid base URI.
     */
    public LastFmConfig {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("apiKey must not be blank");
        }
        apiKey = apiKey.trim();
        baseUri = baseUri == null ? DEFAULT_BASE_URI : baseUri;
        if (baseUri.getScheme() == null || baseUri.getHost() == null || baseUri.getHost().isBlank()) {
            throw new IllegalArgumentException("baseUri must have valid scheme and host");
        }
    }

    /**
     * Builds config targeting {@link #DEFAULT_BASE_URI}.
     */
    public static LastFmConfig of(String apiKey) {
        return new LastFmConfig(apiKey, DEFAULT_BASE_URI);
    }

    /**
     * Loads config from a key-value map (testable alternative to {@link System#getenv()}).
     */
    public static LastFmConfig fromMap(Map<String, String> env) {
        Objects.requireNonNull(env, "env must not be null");
        return of(env.get(ENV_API_KEY));
    }
}
