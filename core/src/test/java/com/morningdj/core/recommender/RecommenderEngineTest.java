package com.morningdj.core.recommender;

import com.morningdj.core.discovery.AntiAiFilter;
import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.SlateDateResolver;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.domain.TrackSlot;
import com.morningdj.core.port.MusicDiscoveryProvider;
import com.morningdj.core.port.MusicDiscoveryProvider.DiscoveryCandidate;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.port.SlateRepository;
import com.morningdj.core.port.TrackHistoryRepository;
import com.morningdj.core.port.YouTubeFeedbackWriter;
import com.morningdj.core.recommender.RecommenderEngine.GenerationResult;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecommenderEngineTest {

    // 2026-12-04 20:30 UTC == 2026-12-05 02:00 IST (Saturday morning in India -> WEEKEND_CHILL)
    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-04T20:30:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
    private static final LocalDate EXPECTED_IST_DATE = LocalDate.of(2026, 12, 5);

    private static final PreviewResolver PREVIEW_RESOLVER = new PreviewResolver() {
        @Override
        public Optional<PreviewReference> resolvePreview(String artist, String title) {
            return Optional.of(PreviewReference.of(
                    PreviewProvider.ITUNES,
                    "id-" + Math.abs((artist + title).hashCode()),
                    "https://audio-ssl.itunes.apple.com/" + Math.abs(title.hashCode()) + ".m4a"
            ));
        }

        @Override
        public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
            return Optional.of(existing);
        }
    };

    @Test
    void excludesCooldownAndSkippedTracksGuaranteesDiverseBackup2AndPopulatesComfortBackup3() {
        AtomicReference<Instant> recordedCutoff = new AtomicReference<>();
        String skippedKey = TrackCandidate.normalizeKey("Skipped Band", "Bad Song");
        String recentKey = TrackCandidate.normalizeKey("Cooldown Act", "Played Yesterday");

        InMemoryHistoryRepo historyRepo = new InMemoryHistoryRepo(
                Set.of(skippedKey, recentKey),
                Map.of(TrackCandidate.normalizeKey("Bon Iver", "Holocene"), "cached-yt-holocene"),
                recordedCutoff
        );
        InMemorySlateRepo slateRepo = new InMemorySlateRepo();

        MusicDiscoveryProvider discovery = (seeds, mood, limit) -> List.of(
                // Must be excluded even though listener count is huge
                new DiscoveryCandidate("Bad Song", "Skipped Band", "", "indie-folk", "Skipped", 900_000, "lastfm"),
                new DiscoveryCandidate("Played Yesterday", "Cooldown Act", "", "indie-folk", "Recent", 900_000, "lastfm"),
                // AI slop must be filtered out
                new DiscoveryCandidate("Fake Beat (Suno)", "Bot", "", "indie-folk", "AI", 900_000, "lastfm"),
                // Ranked #1 for WEEKEND_CHILL (chill/indie-folk tag + listeners)
                new DiscoveryCandidate("Holocene", "Bon Iver", "Bon Iver", "indie-folk", "Chill acoustic", 500_000, "lastfm"),
                // Same genre as Pick #1 -> skipped for Backup #2 in favor of different genre below
                new DiscoveryCandidate("Rosyln", "Bon Iver", "Twilight", "indie-folk", "Chill folk", 450_000, "lastfm"),
                // Different vibe cluster for Backup #2
                new DiscoveryCandidate("Midnight City", "M83", "Hurry Up", "synth-pop", "Upbeat synth", 400_000, "lastfm")
        );

        AtomicInteger searchCalls = new AtomicInteger();
        YouTubeFeedbackWriter fakeYtWriter = new YouTubeFeedbackWriter() {
            @Override
            public Optional<String> resolveVideoId(TrackCandidate track) {
                searchCalls.incrementAndGet();
                return Optional.of("resolved-" + track.title().replace(" ", ""));
            }

            @Override
            public void likeVideo(String videoId) {
            }

            @Override
            public void addToPlaylist(String videoId, String playlistName) {
            }
        };

        RecommenderEngine engine = new RecommenderEngine(
                discovery,
                new AntiAiFilter(PREVIEW_RESOLVER, (a, t) -> true),
                historyRepo,
                slateRepo,
                new SlateDateResolver(FIXED_CLOCK),
                FIXED_CLOCK,
                Optional.of(fakeYtWriter),
                RecommenderConfig.defaults()
        );

        TrackCandidate familiarSeed = TrackCandidate.of(
                "Khudi",
                "The Local Train",
                "Vaaqif",
                "hindi-indie-rock",
                "User YT favorite",
                PreviewReference.of(PreviewProvider.ITUNES, "777", "https://audio-ssl.itunes.apple.com/777.m4a"),
                "yt-seed-khudi"
        );

        GenerationResult result = engine.generateAndPersistTodaySlate(List.of(familiarSeed));
        assertTrue(result.newlyGenerated());

        DailySlate slate = result.slate();
        assertEquals(EXPECTED_IST_DATE, slate.date());

        // Pick #1: Holocene (indie-folk) with cached YT ID (no search call needed!)
        assertEquals("Holocene", slate.slotState(TrackSlot.PRIMARY).track().title());
        assertEquals("cached-yt-holocene", slate.slotState(TrackSlot.PRIMARY).track().youtubeVideoId().orElseThrow());

        // Backup #2: M83 Midnight City (different genre synth-pop!) with newly pre-resolved YT ID
        assertEquals("Midnight City", slate.slotState(TrackSlot.BACKUP_2).track().title());
        assertNotEquals(
                slate.slotState(TrackSlot.PRIMARY).track().genreCluster().toLowerCase(),
                slate.slotState(TrackSlot.BACKUP_2).track().genreCluster().toLowerCase()
        );
        assertEquals("resolved-MidnightCity", slate.slotState(TrackSlot.BACKUP_2).track().youtubeVideoId().orElseThrow());

        // Backup #3: familiar user seed (already had yt-seed-khudi)
        assertEquals("Khudi", slate.slotState(TrackSlot.BACKUP_3).track().title());
        assertEquals("yt-seed-khudi", slate.slotState(TrackSlot.BACKUP_3).track().youtubeVideoId().orElseThrow());

        // Only 1 search call needed (PRIMARY hit history cache; BACKUP_3 already had videoId)
        assertEquals(1, searchCalls.get());
        assertEquals(FIXED_INSTANT.minus(Duration.ofDays(30)), recordedCutoff.get());

        // Second run on the same IST morning is idempotent and does not overwrite today's slate
        GenerationResult secondRun = engine.generateAndPersistTodaySlate(List.of(familiarSeed));
        assertFalse(secondRun.newlyGenerated());
        assertEquals(slate, secondRun.slate());
    }

    @Test
    void throwsInsufficientCandidatesWhenFewerThanThreeValidDistinctTracksExist() {
        InMemoryHistoryRepo historyRepo = new InMemoryHistoryRepo(Set.of(), Map.of(), new AtomicReference<>());
        InMemorySlateRepo slateRepo = new InMemorySlateRepo();

        MusicDiscoveryProvider sparseDiscovery = (seeds, mood, limit) -> List.of(
                new DiscoveryCandidate("Only Track", "Artist A", "", "pop", "reason", 50_000, "lastfm")
        );

        RecommenderEngine engine = new RecommenderEngine(
                sparseDiscovery,
                new AntiAiFilter(PREVIEW_RESOLVER, (a, t) -> true),
                historyRepo,
                slateRepo,
                new SlateDateResolver(FIXED_CLOCK),
                FIXED_CLOCK,
                Optional.empty(),
                RecommenderConfig.defaults()
        );

        assertThrows(InsufficientCandidatesException.class, () -> engine.buildDailySlate(List.of()));
    }

    private static final class InMemoryHistoryRepo implements TrackHistoryRepository {
        private final Set<String> excluded;
        private final Map<String, String> videoCache;
        private final AtomicReference<Instant> capturedCutoff;

        InMemoryHistoryRepo(Set<String> excluded, Map<String, String> videoCache, AtomicReference<Instant> capturedCutoff) {
            this.excluded = new HashSet<>(excluded);
            this.videoCache = new HashMap<>(videoCache);
            this.capturedCutoff = capturedCutoff;
        }

        @Override
        public Set<String> findExcludedTrackKeys(Instant cooldownCutoff) {
            capturedCutoff.set(cooldownCutoff);
            return excluded;
        }

        @Override
        public Optional<String> findCachedYoutubeVideoId(String trackKey) {
            return Optional.ofNullable(videoCache.get(trackKey));
        }

        @Override
        public void recordOutcome(TrackCandidate track, FeedbackAction action, Instant occurredAt, Optional<String> resolvedYoutubeVideoId) {
        }
    }

    private static final class InMemorySlateRepo implements SlateRepository {
        private final Map<LocalDate, DailySlate> store = new HashMap<>();

        @Override
        public Optional<DailySlate> findByDate(LocalDate date) {
            return Optional.ofNullable(store.get(date));
        }

        @Override
        public Optional<DailySlate> findLatestSlate() {
            return store.values().stream().findFirst();
        }

        @Override
        public boolean saveIfAbsent(DailySlate slate) {
            return store.putIfAbsent(slate.date(), slate) == null;
        }

        @Override
        public void update(DailySlate slate) {
            store.put(slate.date(), slate);
        }
    }
}
