package com.morningdj.core.discovery;

import java.net.URI;

/**
 * Configuration for polite rate-limited MusicBrainz WS/2 lookups.
 */
public record MusicBrainzConfig(String userAgent, URI baseUri) {

    /**
     * Official MusicBrainz root URI.
     */
    public static final URI DEFAULT_BASE_URI = URI.create("https://musicbrainz.org");

    /**
     * Descriptive default User-Agent required by MusicBrainz API guidelines.
     */
    public static final String DEFAULT_USER_AGENT =
            "MorningDJ/0.1 (https://github.com/kushagraarora997/morning-dj-alexa-alarm)";

    /**
     * Validates descriptive User-Agent and valid base URI.
     */
    public MusicBrainzConfig {
        userAgent = (userAgent == null || userAgent.isBlank()) ? DEFAULT_USER_AGENT : userAgent.trim();
        baseUri = baseUri == null ? DEFAULT_BASE_URI : baseUri;
        if (baseUri.getScheme() == null || baseUri.getHost() == null || baseUri.getHost().isBlank()) {
            throw new IllegalArgumentException("baseUri must have valid scheme and host");
        }
    }

    /**
     * Creates default MusicBrainz configuration.
     */
    public static MusicBrainzConfig defaults() {
        return new MusicBrainzConfig(DEFAULT_USER_AGENT, DEFAULT_BASE_URI);
    }
}
