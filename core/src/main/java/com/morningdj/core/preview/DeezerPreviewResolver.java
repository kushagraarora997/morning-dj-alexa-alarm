package com.morningdj.core.preview;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.util.TrackTextNormalizer;

import java.net.URI;
import java.util.Objects;
import java.util.Optional;

/**
 * Fallback {@link PreviewResolver} backed by the free public Deezer Track/Search APIs.
 * Supports on-demand {@link #refreshPreview(PreviewReference)} via {@code /track/{id}} so signed
 * {@code dzcdn.net} preview URLs never stay stale between nightly curation and wake-up playback.
 */
public final class DeezerPreviewResolver implements PreviewResolver {

    /**
     * Default public Deezer API base URI.
     */
    public static final URI DEFAULT_BASE_URI = URI.create("https://api.deezer.com");

    private final URI baseUri;
    private final PreviewHttpSupport httpSupport;

    /**
     * Creates a resolver pointing at {@link #DEFAULT_BASE_URI}.
     */
    public DeezerPreviewResolver(ResilientHttpClient httpClient, ObjectMapper objectMapper) {
        this(DEFAULT_BASE_URI, httpClient, objectMapper);
    }

    /**
     * Creates a resolver with an explicit base URI (useful for offline HTTP fakes).
     */
    public DeezerPreviewResolver(URI baseUri, ResilientHttpClient httpClient, ObjectMapper objectMapper) {
        this.baseUri = URI.create(Objects.requireNonNull(baseUri, "baseUri must not be null").toString().replaceAll("/+$", ""));
        this.httpSupport = new PreviewHttpSupport(httpClient, objectMapper);
    }

    @Override
    public Optional<PreviewReference> resolvePreview(String artist, String title) {
        if (artist == null || artist.isBlank() || title == null || title.isBlank()) {
            return Optional.empty();
        }
        String query = TrackTextNormalizer.stripChannelNoise(artist) + " " + TrackTextNormalizer.stripVideoNoise(title);
        URI searchUri = URI.create(
                baseUri + "/search?q=" + TrackTextNormalizer.urlEncode(query) + "&limit=10"
        );

        Optional<JsonNode> root = httpSupport.fetchJson(searchUri, "Deezer");
        if (root.isEmpty()) {
            return Optional.empty();
        }

        return httpSupport.selectBestMatch(
                root.get().path("data"),
                artist,
                title,
                item -> item.path("artist").path("name").asText(""),
                item -> item.path("title").asText(""),
                DeezerPreviewResolver::toPreviewReference
        );
    }

    @Override
    public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
        if (existing == null || existing.provider() != PreviewProvider.DEEZER) {
            return Optional.empty();
        }
        URI trackUri = URI.create(
                baseUri + "/track/" + TrackTextNormalizer.urlEncode(existing.trackId())
        );
        return httpSupport.fetchJson(trackUri, "Deezer track")
                .flatMap(DeezerPreviewResolver::toPreviewReference);
    }

    private static Optional<PreviewReference> toPreviewReference(JsonNode item) {
        long trackId = item.path("id").asLong(0L);
        if (trackId <= 0L) {
            return Optional.empty();
        }
        Optional<URI> previewUri = TrackTextNormalizer.parseHttpsUri(item.path("preview").asText(""));
        if (previewUri.isEmpty()) {
            return Optional.empty();
        }
        Optional<URI> artworkUri = TrackTextNormalizer.parseHttpsUri(item.path("album").path("cover_big").asText(""))
                .or(() -> TrackTextNormalizer.parseHttpsUri(item.path("album").path("cover_medium").asText("")));
        return Optional.of(new PreviewReference(
                PreviewProvider.DEEZER,
                Long.toString(trackId),
                previewUri.get(),
                artworkUri
        ));
    }
}
