package com.morningdj.alexa;

import com.amazon.ask.Skill;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.alexa.MorningDjSkillService.SaveClients;
import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.SlateDateResolver;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.domain.TrackSlot;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.port.SlateRepository;
import com.morningdj.core.port.TrackHistoryRepository;
import com.morningdj.core.port.YouTubeFeedbackWriter;
import com.morningdj.core.state.SlotTransitionStateMachine;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MorningDjAlexaSkillTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-12-07T01:00:00Z"), // 2026-12-07 06:30 IST
            ZoneId.of("Asia/Kolkata")
    );

    @Test
    void launchRefreshesDeezerPreviewEmitsReplaceAllWithCardAndLoops3xDirectiveOnly() throws Exception {
        TestHarness harness = new TestHarness(true);
        DailySlate slate = DailySlate.of(
                TODAY,
                TrackCandidate.of(
                        "Midnight City", "M83", "Hurry Up", "synth-pop", "Matches your upbeat Monday mood.",
                        PreviewReference.of(
                                PreviewProvider.DEEZER,
                                "dz-123",
                                "https://cdns-preview.dzcdn.net/stale.mp3",
                                "https://cdn-images.dzcdn.net/cover.jpg"
                        ),
                        "yt_vid_1"
                ),
                TrackCandidate.of(
                        "Holocene", "Bon Iver", "Bon Iver", "indie-folk", "Different chill vibe.",
                        PreviewReference.of(PreviewProvider.ITUNES, "it-456", "https://audio-ssl.itunes.apple.com/holocene.m4a"),
                        "yt_vid_2"
                ),
                TrackCandidate.of(
                        "Kasoor", "Prateek Kuhad", "Kasoor", "familiar-favorite", "Favorite from your YouTube likes.",
                        PreviewReference.of(PreviewProvider.ITUNES, "it-789", "https://audio-ssl.itunes.apple.com/kasoor.m4a"),
                        "yt_vid_3"
                )
        );
        harness.repo.saveIfAbsent(slate);

        JsonNode launchResp = harness.invokeJson(launchRequestJson());
        JsonNode response = launchResp.path("response");
        assertTrue(response.path("shouldEndSession").asBoolean());
        assertTrue(response.path("outputSpeech").path("ssml").asText().contains("Midnight City"));
        assertEquals("Standard", response.path("card").path("type").asText());

        JsonNode playDirective = response.path("directives").get(0);
        assertEquals("AudioPlayer.Play", playDirective.path("type").asText());
        assertEquals("REPLACE_ALL", playDirective.path("playBehavior").asText());
        JsonNode stream = playDirective.path("audioItem").path("stream");
        assertEquals("https://cdns-preview.dzcdn.net/fresh-dz-123.mp3", stream.path("url").asText());
        assertEquals("2026-12-07|PRIMARY|1", stream.path("token").asText());

        // NearlyFinished loop 1 -> ENQUEUE loop 2 (strictly NO outputSpeech and NO card)
        JsonNode loop2Resp = harness.invokeJson(nearlyFinishedJson("2026-12-07|PRIMARY|1")).path("response");
        assertTrue(loop2Resp.path("outputSpeech").isMissingNode());
        assertTrue(loop2Resp.path("card").isMissingNode());
        JsonNode loop2Dir = loop2Resp.path("directives").get(0);
        assertEquals("ENQUEUE", loop2Dir.path("playBehavior").asText());
        assertEquals("2026-12-07|PRIMARY|2", loop2Dir.path("audioItem").path("stream").path("token").asText());
        assertEquals("2026-12-07|PRIMARY|1", loop2Dir.path("audioItem").path("stream").path("expectedPreviousToken").asText());

        // NearlyFinished loop 2 -> ENQUEUE loop 3
        JsonNode loop3Resp = harness.invokeJson(nearlyFinishedJson("2026-12-07|PRIMARY|2")).path("response");
        assertEquals("2026-12-07|PRIMARY|3",
                loop3Resp.path("directives").get(0).path("audioItem").path("stream").path("token").asText());

        // NearlyFinished loop 3 -> stop enqueueing (empty directives)
        JsonNode loopEndResp = harness.invokeJson(nearlyFinishedJson("2026-12-07|PRIMARY|3")).path("response");
        assertTrue(loopEndResp.path("directives").isMissingNode() || loopEndResp.path("directives").isEmpty());

        // Confirm Launch did not unnecessarily resolve Save clients
        assertFalse(harness.saveClientsInitialized.get());
    }

    @Test
    void nextAndChangeSongSwitchToBackup2AndExhaustionStopsCleanly() throws Exception {
        TestHarness harness = new TestHarness(false);
        harness.repo.saveIfAbsent(sampleSlate());
        harness.invokeJson(launchRequestJson());

        // ChangeSongIntent -> switches PRIMARY -> BACKUP_2
        JsonNode nextResp = harness.invokeJson(intentRequestJson("ChangeSongIntent")).path("response");
        JsonNode stream = nextResp.path("directives").get(0).path("audioItem").path("stream");
        assertEquals("2026-12-07|BACKUP_2|1", stream.path("token").asText());
        assertTrue(harness.repo.findByDate(TODAY).orElseThrow().slotState(TrackSlot.PRIMARY).isSkipped());
        assertEquals(FeedbackAction.SKIPPED, harness.repo.outcomes.get(0));

        // AMAZON.NextIntent -> switches BACKUP_2 -> BACKUP_3
        JsonNode backup3Resp = harness.invokeJson(intentRequestJson("AMAZON.NextIntent")).path("response");
        assertEquals("2026-12-07|BACKUP_3|1",
                backup3Resp.path("directives").get(0).path("audioItem").path("stream").path("token").asText());

        // Skipping last slot -> AudioPlayer.Stop
        JsonNode stopResp = harness.invokeJson(intentRequestJson("AMAZON.NextIntent")).path("response");
        assertEquals("AudioPlayer.Stop", stopResp.path("directives").get(0).path("type").asText());
    }

    @Test
    void saveSongIntentIsIdempotentAcrossRepeatedVoiceCalls() throws Exception {
        TestHarness harness = new TestHarness(false);
        harness.repo.saveIfAbsent(sampleSlate());

        // First save -> executes YT rate, playlist insert, Telegram notification
        JsonNode save1 = harness.invokeJson(intentRequestJson("SaveSongIntent")).path("response");
        assertTrue(save1.path("outputSpeech").path("ssml").asText().contains("Saved Midnight City"));
        assertTrue(save1.path("directives").isMissingNode() || save1.path("directives").isEmpty());
        assertEquals(1, harness.likedIds.size());
        assertEquals(1, harness.playlistAdds.size());
        assertEquals(1, harness.telegramSaves.size());

        // Second save -> idempotent confirmation without duplicate writes or Telegram ping
        JsonNode save2 = harness.invokeJson(intentRequestJson("SaveSongIntent")).path("response");
        assertTrue(save2.path("outputSpeech").path("ssml").asText().contains("Already saved Midnight City"));
        assertEquals(1, harness.likedIds.size());
        assertEquals(1, harness.playlistAdds.size());
        assertEquals(1, harness.telegramSaves.size());
    }

    @Test
    void playbackFailedSwitchesToBackup3WithForcedPreviewRefreshAndStandardControlsWork() throws Exception {
        TestHarness harness = new TestHarness(true);
        harness.repo.saveIfAbsent(sampleSlate());

        JsonNode failedResp = harness.invokeJson(playbackFailedJson("2026-12-07|PRIMARY|1")).path("response");
        JsonNode stream = failedResp.path("directives").get(0).path("audioItem").path("stream");
        assertEquals("2026-12-07|BACKUP_3|1", stream.path("token").asText());
        assertTrue(stream.path("url").asText().contains("fresh-"));

        // Pause -> AudioPlayer.Stop without speech; Resume -> Play active track; Stop -> Stop + goodbye
        JsonNode pauseResp = harness.invokeJson(intentRequestJson("AMAZON.PauseIntent")).path("response");
        assertEquals("AudioPlayer.Stop", pauseResp.path("directives").get(0).path("type").asText());
        assertTrue(pauseResp.path("outputSpeech").isMissingNode());

        JsonNode resumeResp = harness.invokeJson(intentRequestJson("AMAZON.ResumeIntent")).path("response");
        assertEquals("AudioPlayer.Play", resumeResp.path("directives").get(0).path("type").asText());

        JsonNode stopResp = harness.invokeJson(intentRequestJson("AMAZON.StopIntent")).path("response");
        assertEquals("AudioPlayer.Stop", stopResp.path("directives").get(0).path("type").asText());
        assertTrue(stopResp.path("outputSpeech").path("ssml").asText().contains("Goodbye"));
    }

    @Test
    void interactionModelJsonFilesParseCleanlyAndMatchRegisteredIntentHandlers() throws Exception {
        TestHarness harness = new TestHarness(false);
        for (String localeFile : List.of("/interaction-model/en-IN.json", "/interaction-model/en-US.json")) {
            try (InputStream is = MorningDjStreamHandler.class.getResourceAsStream(localeFile)) {
                assertNotNull(is, "Missing resource " + localeFile);
                JsonNode root = MAPPER.readTree(is);
                JsonNode langModel = root.path("interactionModel").path("languageModel");
                assertEquals("morning dj", langModel.path("invocationName").asText());
                JsonNode intents = langModel.path("intents");
                assertTrue(intents.isArray() && intents.size() >= 10);

                for (JsonNode intentNode : intents) {
                    String intentName = intentNode.path("name").asText();
                    JsonNode resp = harness.invokeJson(intentRequestJson(intentName));
                    assertFalse(resp.path("response").isMissingNode(),
                            "Intent " + intentName + " in " + localeFile + " produced invalid response");
                    String ssml = resp.path("response").path("outputSpeech").path("ssml").asText("");
                    assertFalse(ssml.contains("unexpected error"),
                            "Intent " + intentName + " fell through to error handler");
                }
            }
        }

        try (InputStream is = MorningDjStreamHandler.class.getResourceAsStream("/interaction-model/skill-manifest.json")) {
            assertNotNull(is, "Missing skill-manifest.json");
            JsonNode manifest = MAPPER.readTree(is).path("manifest");
            assertEquals("PRIVATE", manifest.path("publishingInformation").path("distributionMode").asText());
            assertEquals("AUDIO_PLAYER", manifest.path("apis").path("custom").path("interfaces").get(0).path("type").asText());
        }
    }

    @Test
    void unhandledExceptionReturnsGracefulSpokenError() throws Exception {
        SlateRepository brokenRepo = new SlateRepository() {
            @Override
            public Optional<DailySlate> findByDate(LocalDate date) {
                throw new IllegalStateException("Simulated DDB outage");
            }

            @Override
            public Optional<DailySlate> findLatestSlate() {
                return Optional.empty();
            }

            @Override
            public boolean saveIfAbsent(DailySlate slate) {
                return false;
            }

            @Override
            public void update(DailySlate slate) {
            }
        };
        TestHarness harness = new TestHarness(brokenRepo, false);
        JsonNode resp = harness.invokeJson(launchRequestJson()).path("response");
        assertTrue(resp.path("outputSpeech").path("ssml").asText().contains("unexpected error"));
    }

    private static DailySlate sampleSlate() {
        return DailySlate.of(
                TODAY,
                TrackCandidate.of(
                        "Midnight City", "M83", "Hurry Up", "synth-pop", "Great energetic opener.",
                        PreviewReference.of(PreviewProvider.ITUNES, "it-1", "https://audio-ssl.itunes.apple.com/it-1.m4a"),
                        "yt-1"
                ),
                TrackCandidate.of(
                        "Holocene", "Bon Iver", "Bon Iver", "indie-folk", "Smooth acoustic switch.",
                        PreviewReference.of(PreviewProvider.ITUNES, "it-2", "https://audio-ssl.itunes.apple.com/it-2.m4a"),
                        "yt-2"
                ),
                TrackCandidate.of(
                        "Kasoor", "Prateek Kuhad", "Kasoor", "familiar-favorite", "Warm comfort pick.",
                        PreviewReference.of(PreviewProvider.ITUNES, "it-3", "https://audio-ssl.itunes.apple.com/it-3.m4a"),
                        "yt-3"
                )
        );
    }

    private static String launchRequestJson() {
        return """
                {
                  "version": "1.0",
                  "session": {"new": true, "sessionId": "amzn1.echo-api.session.1", "application": {"applicationId": "amzn1.ask.skill.test"}},
                  "context": {"System": {"application": {"applicationId": "amzn1.ask.skill.test"}}},
                  "request": {"type": "LaunchRequest", "requestId": "amzn1.echo-api.request.1", "timestamp": "2026-12-07T01:00:00Z", "locale": "en-IN"}
                }
                """;
    }

    private static String intentRequestJson(String intentName) {
        return """
                {
                  "version": "1.0",
                  "session": {"new": true, "sessionId": "amzn1.echo-api.session.2", "application": {"applicationId": "amzn1.ask.skill.test"}},
                  "context": {"System": {"application": {"applicationId": "amzn1.ask.skill.test"}}},
                  "request": {
                    "type": "IntentRequest",
                    "requestId": "amzn1.echo-api.request.2",
                    "timestamp": "2026-12-07T01:01:00Z",
                    "locale": "en-IN",
                    "intent": {"name": "%s", "confirmationStatus": "NONE"}
                  }
                }
                """.formatted(intentName);
    }

    private static String nearlyFinishedJson(String token) {
        return """
                {
                  "version": "1.0",
                  "context": {"System": {"application": {"applicationId": "amzn1.ask.skill.test"}}},
                  "request": {
                    "type": "AudioPlayer.PlaybackNearlyFinished",
                    "requestId": "amzn1.echo-api.request.3",
                    "timestamp": "2026-12-07T01:01:25Z",
                    "locale": "en-IN",
                    "token": "%s",
                    "offsetInMilliseconds": 29000
                  }
                }
                """.formatted(token);
    }

    private static String playbackFailedJson(String token) {
        return """
                {
                  "version": "1.0",
                  "context": {"System": {"application": {"applicationId": "amzn1.ask.skill.test"}}},
                  "request": {
                    "type": "AudioPlayer.PlaybackFailed",
                    "requestId": "amzn1.echo-api.request.4",
                    "timestamp": "2026-12-07T01:01:05Z",
                    "locale": "en-IN",
                    "token": "%s",
                    "error": {"type": "MEDIA_ERROR_UNKNOWN", "message": "HTTP 403 expired"}
                  }
                }
                """.formatted(token);
    }

    private static final class TestHarness {
        final InMemoryRepo repo = new InMemoryRepo();
        final List<String> likedIds = new ArrayList<>();
        final List<String> playlistAdds = new ArrayList<>();
        final List<String> telegramSaves = new ArrayList<>();
        final AtomicBoolean saveClientsInitialized = new AtomicBoolean(false);
        final MorningDjStreamHandler handler;

        TestHarness(boolean enableRefresh) {
            this(null, enableRefresh);
        }

        TestHarness(SlateRepository customRepo, boolean enableRefresh) {
            SlateRepository effectiveRepo = customRepo == null ? repo : customRepo;
            PreviewResolver resolver = new PreviewResolver() {
                @Override
                public Optional<PreviewReference> resolvePreview(String artist, String title) {
                    return Optional.empty();
                }

                @Override
                public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
                    if (!enableRefresh) {
                        return Optional.of(existing);
                    }
                    String prefix = existing.provider() == PreviewProvider.DEEZER
                            ? "https://cdns-preview.dzcdn.net/fresh-"
                            : "https://audio-ssl.itunes.apple.com/fresh-";
                    return Optional.of(PreviewReference.of(
                            existing.provider(),
                            existing.trackId(),
                            prefix + existing.trackId() + ".mp3",
                            existing.artworkUrl().map(Object::toString).orElse(null)
                    ));
                }
            };
            YouTubeFeedbackWriter writer = new YouTubeFeedbackWriter() {
                @Override
                public Optional<String> resolveVideoId(TrackCandidate track) {
                    return Optional.of("resolved_" + track.trackKey());
                }

                @Override
                public void likeVideo(String videoId) {
                    likedIds.add(videoId);
                }

                @Override
                public void addToPlaylist(String videoId, String playlistName) {
                    playlistAdds.add(videoId + "@" + playlistName);
                }
            };
            NotificationSender notifier = new NotificationSender() {
                @Override
                public NotificationResult sendSavedSong(TrackCandidate savedTrack, String playlistName, Optional<String> id) {
                    telegramSaves.add(savedTrack.trackKey());
                    return NotificationResult.ok(200);
                }

                @Override
                public NotificationResult sendOperationalAlert(String alertTitle, String details) {
                    return NotificationResult.ok(200);
                }
            };
            MorningDjSkillService service = new MorningDjSkillService(
                    effectiveRepo,
                    repo,
                    resolver,
                    new SlotTransitionStateMachine(),
                    new SlateDateResolver(FIXED_CLOCK),
                    FIXED_CLOCK,
                    () -> {
                        saveClientsInitialized.set(true);
                        return new SaveClients(writer, notifier, "Alexa Morning Discography");
                    }
            );
            Skill skill = MorningDjStreamHandler.buildSkill(service, Optional.empty());
            this.handler = new MorningDjStreamHandler(skill);
        }

        JsonNode invokeJson(String requestJson) throws Exception {
            ByteArrayInputStream in = new ByteArrayInputStream(requestJson.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            handler.handleRequest(in, out, null);
            return MAPPER.readTree(out.toByteArray());
        }
    }

    private static final class InMemoryRepo implements SlateRepository, TrackHistoryRepository {
        final Map<LocalDate, DailySlate> slates = new HashMap<>();
        final List<FeedbackAction> outcomes = new ArrayList<>();

        @Override
        public Optional<DailySlate> findByDate(LocalDate date) {
            return Optional.ofNullable(slates.get(date));
        }

        @Override
        public Optional<DailySlate> findLatestSlate() {
            return slates.entrySet().stream()
                    .max(Map.Entry.comparingByKey())
                    .map(Map.Entry::getValue);
        }

        @Override
        public boolean saveIfAbsent(DailySlate slate) {
            return slates.putIfAbsent(slate.date(), slate) == null;
        }

        @Override
        public void update(DailySlate slate) {
            slates.put(slate.date(), slate);
        }

        @Override
        public Set<String> findExcludedTrackKeys(Instant cooldownCutoff) {
            return Set.of();
        }

        @Override
        public Optional<String> findCachedYoutubeVideoId(String trackKey) {
            return Optional.empty();
        }

        @Override
        public void recordOutcome(TrackCandidate track, FeedbackAction action, Instant occurredAt, Optional<String> id) {
            if (action == FeedbackAction.SKIPPED || action == FeedbackAction.SAVED) {
                outcomes.add(action);
            }
        }
    }
}
