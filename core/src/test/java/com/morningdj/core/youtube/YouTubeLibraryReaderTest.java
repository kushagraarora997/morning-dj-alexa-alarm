package com.morningdj.core.youtube;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.http.RetryPolicy;
import com.morningdj.core.youtube.YouTubeLibraryReader.ParsedTrack;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class YouTubeLibraryReaderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final YouTubeConfig CONFIG = YouTubeConfig.of("cid", "csec", "rtok");

    @Test
    void filtersNonMusicLikedVideosKeepsCategory10AndCleansTitles() throws Exception {
        AtomicInteger tokenCounter = new AtomicInteger();
        AtomicBoolean forcedUnauthorizedOnce = new AtomicBoolean(false);

        ResilientHttpClient http = new ResilientHttpClient(req -> {
            String uri = req.uri().toString();
            if (uri.contains("oauth2.googleapis.com/token")) {
                return new HttpResponseData(200, Map.of(),
                        "{\"access_token\":\"tok-" + tokenCounter.incrementAndGet() + "\",\"expires_in\":3600}");
            }
            if (uri.contains("/channels?") && !forcedUnauthorizedOnce.getAndSet(true)) {
                // Verify 401 automatically invalidates OAuth token and retries once cleanly
                return new HttpResponseData(401, Map.of(), "{\"error\":\"unauthorized\"}");
            }
            if (uri.contains("/channels?")) {
                return new HttpResponseData(200, Map.of(), """
                        {"items":[{"contentDetails":{"relatedPlaylists":{"likes":"LL123"}}}]}
                        """);
            }
            if (uri.contains("/playlistItems?") && uri.contains("playlistId=LL123")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "items": [
                            {"contentDetails":{"videoId":"vid-vlog"},"snippet":{"title":"My Morning Routine Vlog","channelTitle":"TechDaily"}},
                            {"contentDetails":{"videoId":"vid-song1"},"snippet":{"title":"The Local Train - Khudi [Official Audio] (4K)","channelTitle":"LocalTrainVEVO"}},
                            {"contentDetails":{"videoId":"vid-song2"},"snippet":{"title":"Holocene (Lyrics)","channelTitle":"Bon Iver - Topic"}}
                          ]
                        }
                        """);
            }
            if (uri.contains("/videos?")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "items": [
                            {"id":"vid-vlog","snippet":{"categoryId":"22","title":"My Morning Routine Vlog","channelTitle":"TechDaily"}},
                            {"id":"vid-song1","snippet":{"categoryId":"10","title":"The Local Train - Khudi [Official Audio] (4K)","channelTitle":"LocalTrainVEVO"}},
                            {"id":"vid-song2","snippet":{"categoryId":"10","title":"Holocene (Lyrics)","channelTitle":"Bon Iver - Topic"}}
                          ]
                        }
                        """);
            }
            if (uri.contains("/playlists?")) {
                return new HttpResponseData(200, Map.of(), """
                        {"items":[{"id":"PL-CHILL","snippet":{"title":"Morning Chill"}}]}
                        """);
            }
            if (uri.contains("/playlistItems?") && uri.contains("playlistId=PL-CHILL")) {
                return new HttpResponseData(200, Map.of(), """
                        {
                          "items": [
                            {"contentDetails":{"videoId":"vid-deleted"},"snippet":{"title":"Deleted video","videoOwnerChannelTitle":""}},
                            {"contentDetails":{"videoId":"vid-song1"},"snippet":{"title":"The Local Train - Khudi (Official Video)","videoOwnerChannelTitle":"LocalTrain"}},
                            {"contentDetails":{"videoId":"vid-song3"},"snippet":{"title":"M83 - Midnight City [Official Video]","videoOwnerChannelTitle":"M83"}}
                          ]
                        }
                        """);
            }
            return new HttpResponseData(404, Map.of(), "{}");
        }, noSleepPolicy());

        YouTubeOAuthClient oauth = new YouTubeOAuthClient(
                CONFIG,
                http,
                MAPPER,
                Clock.fixed(Instant.parse("2026-12-05T02:00:00Z"), ZoneOffset.UTC),
                Optional.empty()
        );
        YouTubeLibraryReader reader = new YouTubeLibraryReader(CONFIG, oauth, http, MAPPER);

        List<ParsedTrack> seeds = reader.readTasteSeedTracks(25, 10, 25);

        assertEquals(2, tokenCounter.get());
        assertEquals(3, seeds.size());
        assertEquals(new ParsedTrack("vid-song1", "The Local Train", "Khudi", "Liked Music"), seeds.get(0));
        assertEquals(new ParsedTrack("vid-song2", "Bon Iver", "Holocene", "Liked Music"), seeds.get(1));
        assertEquals(new ParsedTrack("vid-song3", "M83", "Midnight City", "Morning Chill"), seeds.get(2));
    }

    private static RetryPolicy noSleepPolicy() {
        return new RetryPolicy(1, Duration.ZERO, Duration.ZERO, d -> {});
    }
}
