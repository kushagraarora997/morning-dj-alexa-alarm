package com.morningdj.core.preview;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.port.PreviewResolver;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Chain-of-Responsibility {@link PreviewResolver} trying ordered official providers (iTunes -> Deezer).
 */
public final class ChainedPreviewResolver implements PreviewResolver {

    private final List<PreviewResolver> resolvers;

    /**
     * Wraps an explicit non-empty ordered list of resolvers.
     */
    public ChainedPreviewResolver(List<PreviewResolver> resolvers) {
        Objects.requireNonNull(resolvers, "resolvers must not be null");
        if (resolvers.isEmpty()) {
            throw new IllegalArgumentException("At least one PreviewResolver must be supplied");
        }
        this.resolvers = List.copyOf(resolvers);
    }

    /**
     * Creates the default production chain: iTunes primary -> Deezer fallback.
     */
    public static ChainedPreviewResolver ofDefaults(ResilientHttpClient httpClient, ObjectMapper objectMapper) {
        return new ChainedPreviewResolver(List.of(
                new ItunesPreviewResolver(httpClient, objectMapper),
                new DeezerPreviewResolver(httpClient, objectMapper)
        ));
    }

    @Override
    public Optional<PreviewReference> resolvePreview(String artist, String title) {
        for (PreviewResolver resolver : resolvers) {
            Optional<PreviewReference> resolved = resolver.resolvePreview(artist, title);
            if (resolved.isPresent()) {
                return resolved;
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
        if (existing == null) {
            return Optional.empty();
        }
        for (PreviewResolver resolver : resolvers) {
            Optional<PreviewReference> refreshed = resolver.refreshPreview(existing);
            if (refreshed.isPresent()) {
                return refreshed;
            }
        }
        return Optional.empty();
    }
}
