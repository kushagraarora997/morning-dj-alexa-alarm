package com.morningdj.core.port;

import com.morningdj.core.domain.PreviewReference;

import java.util.Optional;

/**
 * Strategy / Chain-of-Responsibility port for resolving and refreshing official HTTPS 30-second audio previews.
 */
public interface PreviewResolver {

    /**
     * Resolves a verified HTTPS 30-second preview for {@code artist} and {@code title}.
     */
    Optional<PreviewReference> resolvePreview(String artist, String title);

    /**
     * Refreshes an existing preview URL by stable provider track ID (useful for short-lived Deezer URLs).
     */
    Optional<PreviewReference> refreshPreview(PreviewReference existing);
}
