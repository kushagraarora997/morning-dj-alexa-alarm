package com.morningdj.recommender;

import com.morningdj.core.discovery.AntiAiFilter;
import com.morningdj.core.discovery.ReleaseVerifier;
import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.SlateDateResolver;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.port.MusicDiscoveryProvider;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.port.SlateRepository;
import com.morningdj.core.port.TrackHistoryRepository;
import com.morningdj.core.recommender.RecommenderConfig;
import com.morningdj.core.recommender.RecommenderEngine;
import com.morningdj.core.youtube.YouTubeOAuthException;
import com.morningdj.recommender.RecommenderOrchestrator.NightlyRunResult;
import org.junit.jupiter.api.Test;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecommenderOrchestratorTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-12-06T20:30:00Z"), // 2026-12-07 02:00 IST (Monday -> UPBEAT)
            ZoneId.of("Asia/Kolkata")
    );

    @Test
    void runsNightlyCurationIdempotentlyAndReturnsLambdaSummary() {
        InMemoryRepo repo = new InMemoryRepo();
        RecordingNotifier notifier = new RecordingNotifier();
        RecommenderEngine engine = buildEngine(repo);

        List<TrackCandidate> seeds = List.of(TrackCandidate.of(
                "Kasoor",
                "Prateek Kuhad",
                "Kasoor",
                "familiar-favorite",
                "Liked on YouTube Music",
                PreviewReference.of(PreviewProvider.ITUNES, "seed1", "https://cdn.example.com/seed1.m4a"),
                "vid_seed1"
        ));
        RecommenderOrchestrator orchestrator = new RecommenderOrchestrator(() -> seeds, engine, notifier);
        RecommenderLambdaHandler handler = new RecommenderLambdaHandler(() -> orchestrator);

        Map<String, Object> first = handler.handleRequest(Map.of("trigger", "eventbridge-nightly"), null);
        assertEquals("OK", first.get("status"));
        assertEquals("2026-12-07", first.get("slateDate"));
        assertEquals(Boolean.TRUE, first.get("newlyGenerated"));
        assertEquals(1, first.get("seedCount"));

        // Second invocation for the same day must be idempotent without sending alerts.
        NightlyRunResult second = orchestrator.runNightly("manual-retry");
        assertFalse(second.newlyGenerated());
        assertEquals(first.get("primaryTrackKey"), second.primaryTrackKey());
        assertTrue(notifier.alerts.isEmpty());
    }

    @Test
    void sendsTelegramOperationalAlertWhenZeroSeedsOrCurationFailureOccurs() {
        InMemoryRepo repo = new InMemoryRepo();
        RecordingNotifier notifier = new RecordingNotifier();
        RecommenderOrchestrator orchestrator = new RecommenderOrchestrator(
                List::of,
                buildEngine(repo),
                notifier
        );

        assertThrows(IllegalStateException.class, () -> orchestrator.runNightly("eventbridge-nightly"));
        assertEquals(1, notifier.alerts.size());
        assertTrue(notifier.alerts.get(0).contains("Nightly Curation Failed"));
    }

    @Test
    void propagatesOAuthExceptionWithoutSendingDuplicateOperationalAlert() {
        InMemoryRepo repo = new InMemoryRepo();
        RecordingNotifier notifier = new RecordingNotifier();
        RecommenderOrchestrator orchestrator = new RecommenderOrchestrator(
                () -> {
                    throw new YouTubeOAuthException("Refresh token expired (invalid_grant)");
                },
                buildEngine(repo),
                notifier
        );

        assertThrows(YouTubeOAuthException.class, () -> orchestrator.runNightly("eventbridge-nightly"));
        assertTrue(notifier.alerts.isEmpty());
    }

    private static RecommenderEngine buildEngine(InMemoryRepo repo) {
        MusicDiscoveryProvider discovery = (seeds, mood, limit) -> List.of(
                new MusicDiscoveryProvider.DiscoveryCandidate(
                        "Midnight City", "M83", "Hurry Up", "synth-pop", "Similar upbeat track", 900_000L, "lastfm"
                ),
                new MusicDiscoveryProvider.DiscoveryCandidate(
                        "Holocene", "Bon Iver", "Bon Iver", "indie-folk", "Different chill vibe", 700_000L, "lastfm"
                )
        );
        PreviewResolver preview = new PreviewResolver() {
            @Override
            public Optional<PreviewReference> resolvePreview(String artist, String title) {
                String slug = title.toLowerCase().replace(" ", "-");
                return Optional.of(PreviewReference.of(
                        PreviewProvider.ITUNES,
                        slug,
                        "https://audio-ssl.itunes.apple.com/" + slug + ".m4a"
                ));
            }

            @Override
            public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
                return Optional.of(existing);
            }
        };
        ReleaseVerifier verifier = (artist, title) -> true;
        return new RecommenderEngine(
                discovery,
                new AntiAiFilter(preview, verifier),
                repo,
                repo,
                new SlateDateResolver(FIXED_CLOCK),
                FIXED_CLOCK,
                Optional.empty(),
                RecommenderConfig.defaults()
        );
    }

    private static final class InMemoryRepo implements SlateRepository, TrackHistoryRepository {
        private final Map<LocalDate, DailySlate> slates = new HashMap<>();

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
        }
    }

    private static final class RecordingNotifier implements NotificationSender {
        final List<String> alerts = new ArrayList<>();

        @Override
        public NotificationResult sendSavedSong(TrackCandidate savedTrack, String playlistName, Optional<String> id) {
            return NotificationResult.ok(200);
        }

        @Override
        public NotificationResult sendOperationalAlert(String alertTitle, String details) {
            alerts.add(alertTitle + ": " + details);
            return NotificationResult.ok(200);
        }
    }
}
