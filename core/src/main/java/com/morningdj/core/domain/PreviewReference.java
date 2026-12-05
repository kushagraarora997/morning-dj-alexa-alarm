package com.morningdj.core.domain;

import java.net.URI;
import java.util.Objects;
import java.util.Optional;

/**
 * Verified official preview reference pointing to a stable provider track ID and an HTTPS audio preview URL.
 */
public record PreviewReference(
        PreviewProvider provider,
        String trackId,
        URI previewUrl,
        Optional<URI> artworkUrl
) {
    /**
     * Validates provider, non-blank track ID, and strict HTTPS scheme for playback compatibility with Alexa.
     */
    public PreviewReference {
        Objects.requireNonNull(provider, "provider must not be null");
        if (trackId == null || trackId.isBlank()) {
            throw new IllegalArgumentException("trackId must not be blank");
        }
        trackId = trackId.trim();
        validateHttpsUri(previewUrl, "previewUrl");
        artworkUrl = artworkUrl == null ? Optional.empty() : artworkUrl;
        artworkUrl.ifPresent(uri -> validateHttpsUri(uri, "artworkUrl"));
    }

    /**
     * Convenience factory accepting String URLs without artwork.
     */
    public static PreviewReference of(PreviewProvider provider, String trackId, String previewUrl) {
        return new PreviewReference(provider, trackId, URI.create(requireNonBlankUrl(previewUrl, "previewUrl")), Optional.empty());
    }

    /**
     * Convenience factory accepting String URLs with optional artwork.
     */
    public static PreviewReference of(
            PreviewProvider provider,
            String trackId,
            String previewUrl,
            String artworkUrl
    ) {
        Optional<URI> artwork = (artworkUrl == null || artworkUrl.isBlank())
                ? Optional.empty()
                : Optional.of(URI.create(artworkUrl.trim()));
        return new PreviewReference(provider, trackId, URI.create(requireNonBlankUrl(previewUrl, "previewUrl")), artwork);
    }

    private static String requireNonBlankUrl(String url, String field) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return url.trim();
    }

    private static void validateHttpsUri(URI uri, String field) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException(field + " must be a valid HTTPS URI with host");
        }
    }
}
