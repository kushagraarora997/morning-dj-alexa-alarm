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
 * Primary {@link PreviewResolver} using the free official iTunes Search & Lookup APIs
 * returning direct HTTPS {@code .m4a} 30-second preview URLs.
 */
public final class ItunesPreviewResolver implements PreviewResolver {

    /**
     * Default Apple iTunes Search API base URI.
     */
    public static final URI DEFAULT_BASE_URI = URI.create("https://itunes.apple.com");

    private final URI baseUri;
    private final PreviewHttpSupport httpSupport;

    /**
     * Creates a resolver pointing at {@link #DEFAULT_BASE_URI}.
     */
    public ItunesPreviewResolver(ResilientHttpClient httpClient, ObjectMapper objectMapper) {
        this(DEFAULT_BASE_URI, httpClient, objectMapper);
    }

    /**
     * Creates a resolver with an explicit base URI (useful for offline HTTP fakes).
     */
    public ItunesPreviewResolver(URI baseUri, ResilientHttpClient httpClient, ObjectMapper objectMapper) {
        this.baseUri = URI.create(Objects.requireNonNull(baseUri, "baseUri must not be null").toString().replaceAll("/+$", ""));
        this.httpSupport = new PreviewHttpSupport(httpClient, objectMapper);
    }

    @Override
    public Optional<PreviewReference> resolvePreview(String artist, String title) {
        if (artist == null || artist.isBlank() || title == null || title.isBlank()) {
            return Optional.empty();
        }
        String term = TrackTextNormalizer.stripChannelNoise(artist) + " " + TrackTextNormalizer.stripVideoNoise(title);
        URI searchUri = URI.create(
                baseUri + "/search?term=" + TrackTextNormalizer.urlEncode(term) + "&media=music&entity=song&limit=10"
        );

        Optional<JsonNode> root = httpSupport.fetchJson(searchUri, "iTunes");
        if (root.isEmpty()) {
            return Optional.empty();
        }

        return httpSupport.selectBestMatch(
                root.get().path("results"),
                artist,
                title,
                item -> item.path("artistName").asText(""),
                item -> item.path("trackName").asText(""),
                ItunesPreviewResolver::toPreviewReference
        );
    }

    @Override
    public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
        if (existing == null || existing.provider() != PreviewProvider.ITUNES) {
            return Optional.empty();
        }
        URI lookupUri = URI.create(
                baseUri + "/lookup?id=" + TrackTextNormalizer.urlEncode(existing.trackId())
        );
        return httpSupport.fetchJson(lookupUri, "iTunes lookup")
                .map(root -> root.path("results"))
                .filter(results -> results.isArray() && !results.isEmpty())
                .flatMap(results -> toPreviewReference(results.get(0)));
    }

    private static Optional<PreviewReference> toPreviewReference(JsonNode item) {
        long trackId = item.path("trackId").asLong(0L);
        if (trackId <= 0L) {
            return Optional.empty();
        }
        Optional<URI> previewUri = TrackTextNormalizer.parseHttpsUri(item.path("previewUrl").asText(""));
        if (previewUri.isEmpty()) {
            return Optional.empty();
        }
        Optional<URI> artworkUri = TrackTextNormalizer.parseHttpsUri(item.path("artworkUrl100").asText(""));
        return Optional.of(new PreviewReference(
                PreviewProvider.ITUNES,
                Long.toString(trackId),
                previewUri.get(),
                artworkUri
        ));
    }
}
