package com.morningdj.recommender;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.HttpTransport;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.http.RetryPolicy;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.youtube.YouTubeConfig;
import com.morningdj.core.youtube.YouTubeLibraryReader;
import com.morningdj.core.youtube.YouTubeOAuthClient;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class YouTubeTasteSeedSourceTest {

    @Test
    void hydratesPlayableSeedsUpToMaxLimitAndSkipsUnresolvableTracks() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        Clock clock = Clock.fixed(Instant.parse("2026-12-06T20:30:00Z"), ZoneOffset.UTC);

        HttpTransport transport = req -> {
            String url = req.uri().toString();
            if (url.equals("https://oauth2.googleapis.com/token")) {
                return new HttpResponseData(200, Map.of(), "{\"access_token\":\"tok\",\"expires_in\":3600}");
            }
            if (url.contains("/channels?part=contentDetails&mine=true")) {
                return new HttpResponseData(200, Map.of(), """
                        {"items":[{"contentDetails":{"relatedPlaylists":{"likes":"LL"}}}]}
                        """);
            }
            if (url.contains("/playlistItems") && url.contains("playlistId=LL")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "items": [
                            {"snippet":{"title":"Prateek Kuhad - Kasoor (Official Video)","channelTitle":"Prateek Kuhad","resourceId":{"videoId":"vid1"}}},
                            {"snippet":{"title":"Unknown Track","channelTitle":"Unknown Artist","resourceId":{"videoId":"vid2"}}},
                            {"snippet":{"title":"Daft Punk - Instant Crush","channelTitle":"Daft Punk","resourceId":{"videoId":"vid3"}}}
                          ]
                        }
                        """);
            }
            if (url.contains("/videos?part=snippet")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "items": [
                            {"id":"vid1","snippet":{"categoryId":"10","title":"Prateek Kuhad - Kasoor (Official Video)","channelTitle":"Prateek Kuhad"}},
                            {"id":"vid2","snippet":{"categoryId":"10","title":"Unknown Track","channelTitle":"Unknown Artist"}},
                            {"id":"vid3","snippet":{"categoryId":"10","title":"Daft Punk - Instant Crush","channelTitle":"Daft Punk"}}
                          ]
                        }
                        """);
            }
            if (url.contains("/playlists?part=snippet&mine=true")) {
                return new HttpResponseData(200, Map.of(), "{\"items\":[]}");
            }
            throw new AssertionError("Unexpected request URI: " + url);
        };

        ResilientHttpClient http = new ResilientHttpClient(
                transport,
                new RetryPolicy(1, Duration.ZERO, Duration.ZERO, d -> { })
        );
        YouTubeConfig config = new YouTubeConfig(
                "cid", "csec", "ref", "Alexa Morning Discography",
                YouTubeConfig.DEFAULT_API_BASE_URI, YouTubeConfig.DEFAULT_TOKEN_URI
        );
        YouTubeOAuthClient oauth = new YouTubeOAuthClient(config, http, mapper, clock, Optional.empty());
        YouTubeLibraryReader libraryReader = new YouTubeLibraryReader(config, oauth, http, mapper);

        PreviewResolver previewResolver = new PreviewResolver() {
            @Override
            public Optional<PreviewReference> resolvePreview(String artist, String title) {
                if ("Unknown Track".equalsIgnoreCase(title)) {
                    return Optional.empty();
                }
                return Optional.of(PreviewReference.of(
                        PreviewProvider.ITUNES,
                        title.toLowerCase().replace(" ", "-"),
                        "https://audio-ssl.itunes.apple.com/" + title.toLowerCase().replace(" ", "-") + ".m4a"
                ));
            }

            @Override
            public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
                return Optional.of(existing);
            }
        };

        YouTubeTasteSeedSource seedSource = new YouTubeTasteSeedSource(libraryReader, previewResolver, 20, 0, 0, 1);
        List<TrackCandidate> limited = seedSource.loadSeedTracks();
        assertEquals(1, limited.size());
        assertEquals("Kasoor", limited.get(0).title());
        assertEquals("vid1", limited.get(0).youtubeVideoId().orElseThrow());

        YouTubeTasteSeedSource fullSource = new YouTubeTasteSeedSource(libraryReader, previewResolver, 20, 1, 10, 5);
        List<TrackCandidate> hydrated = fullSource.loadSeedTracks();
        assertEquals(2, hydrated.size());
        assertEquals("Instant Crush", hydrated.get(1).title());
        assertEquals("vid3", hydrated.get(1).youtubeVideoId().orElseThrow());
    }
}
