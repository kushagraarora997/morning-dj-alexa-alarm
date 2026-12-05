package com.morningdj.core.recommender;

import com.morningdj.core.discovery.AntiAiFilter;
import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.MorningMood;
import com.morningdj.core.domain.SlateDateResolver;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.port.MusicDiscoveryProvider;
import com.morningdj.core.port.MusicDiscoveryProvider.DiscoveryCandidate;
import com.morningdj.core.port.SlateRepository;
import com.morningdj.core.port.TrackHistoryRepository;
import com.morningdj.core.port.YouTubeFeedbackWriter;
import com.morningdj.core.util.LogDiagnostics;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Orchestrates nightly wake-up curation: excludes cooldown/skipped tracks, scores candidates
 * by schedule mood ({@link MorningMood}) and organic listener proof, enforces Pick #1 vs. Backup #2
 * genre diversity, selects a comfort Backup #3, pre-resolves YouTube video IDs, and persists idempotently.
 */
public final class RecommenderEngine {

    /**
     * Outcome of {@link #generateAndPersistTodaySlate(List)}.
     */
    public record GenerationResult(DailySlate slate, boolean newlyGenerated) {
    }

    private static final System.Logger LOGGER = System.getLogger(RecommenderEngine.class.getName());

    private static final List<String> UPBEAT_TAGS = List.of(
            "rock", "pop", "synth-pop", "indie-rock", "hindi-indie-rock", "electronic",
            "dance", "funk", "hip-hop", "energetic", "upbeat", "disco", "punk"
    );
    private static final List<String> CHILL_TAGS = List.of(
            "chill", "acoustic", "folk", "indie-folk", "jazz", "lo-fi", "ambient",
            "soul", "r&b", "downtempo", "singer-songwriter", "classical", "sufi"
    );

    private final MusicDiscoveryProvider discoveryProvider;
    private final AntiAiFilter antiAiFilter;
    private final TrackHistoryRepository historyRepository;
    private final SlateRepository slateRepository;
    private final SlateDateResolver dateResolver;
    private final Clock clock;
    private final Optional<YouTubeFeedbackWriter> videoIdResolver;
    private final RecommenderConfig config;

    /**
     * Creates an engine with default configuration and optional YouTube video ID pre-resolver.
     */
    public RecommenderEngine(
            MusicDiscoveryProvider discoveryProvider,
            AntiAiFilter antiAiFilter,
            TrackHistoryRepository historyRepository,
            SlateRepository slateRepository,
            SlateDateResolver dateResolver,
            Clock clock,
            Optional<YouTubeFeedbackWriter> videoIdResolver,
            RecommenderConfig config
    ) {
        this.discoveryProvider = Objects.requireNonNull(discoveryProvider, "discoveryProvider must not be null");
        this.antiAiFilter = Objects.requireNonNull(antiAiFilter, "antiAiFilter must not be null");
        this.historyRepository = Objects.requireNonNull(historyRepository, "historyRepository must not be null");
        this.slateRepository = Objects.requireNonNull(slateRepository, "slateRepository must not be null");
        this.dateResolver = Objects.requireNonNull(dateResolver, "dateResolver must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.videoIdResolver = Objects.requireNonNull(videoIdResolver, "videoIdResolver must not be null");
        this.config = Objects.requireNonNull(config, "config must not be null");
    }

    /**
     * Idempotently builds and stores today's {@link DailySlate} unless one already exists in {@link SlateRepository}.
     */
    public GenerationResult generateAndPersistTodaySlate(List<TrackCandidate> seedTracks) {
        LocalDate today = dateResolver.today();
        Optional<DailySlate> existing = slateRepository.findByDate(today);
        if (existing.isPresent()) {
            return new GenerationResult(existing.get(), false);
        }

        DailySlate built = buildDailySlate(seedTracks);
        boolean saved = slateRepository.saveIfAbsent(built);
        if (!saved) {
            return new GenerationResult(slateRepository.findByDate(today).orElse(built), false);
        }
        return new GenerationResult(built, true);
    }

    /**
     * Builds today's 3-slot slate applying cooldown filtering, anti-AI/preview verification,
     * Pick #1 vs. Backup #2 genre separation, and optional YouTube video ID caching.
     */
    public DailySlate buildDailySlate(List<TrackCandidate> seedTracks) {
        Objects.requireNonNull(seedTracks, "seedTracks must not be null");

        LocalDate today = dateResolver.today();
        MorningMood mood = dateResolver.moodFor(today);
        Instant cooldownCutoff = clock.instant().minus(config.cooldownWindow());
        Set<String> excludedKeys = historyRepository.findExcludedTrackKeys(cooldownCutoff);

        List<DiscoveryCandidate> discovered = discoveryProvider.discoverCandidates(
                seedTracks,
                mood,
                config.discoveryLimit()
        );

        List<DiscoveryCandidate> rankedRaw = filterAndRankRaw(discovered, excludedKeys, mood);
        List<TrackCandidate> verifiedDiscoveries = verifyCandidates(rankedRaw);

        // Include non-excluded user seed favorites as a familiar fallback pool (primarily for Backup #3 or cross-genre #2)
        List<TrackCandidate> eligibleSeeds = new ArrayList<>();
        for (TrackCandidate seed : seedTracks) {
            if (!excludedKeys.contains(seed.trackKey())) {
                eligibleSeeds.add(seed);
            }
        }

        try {
            TrackCandidate primary = pickPrimary(verifiedDiscoveries, eligibleSeeds);
            TrackCandidate backup2 = pickDifferentGenreBackup(primary, verifiedDiscoveries, eligibleSeeds);
            TrackCandidate backup3 = pickComfortFallback(primary, backup2, eligibleSeeds, verifiedDiscoveries);

            DailySlate slate = DailySlate.of(
                    today,
                    ensureYoutubeVideoId(primary),
                    ensureYoutubeVideoId(backup2),
                    ensureYoutubeVideoId(backup3)
            );
            LOGGER.log(System.Logger.Level.INFO,
                    "[MDJ-REC-BUILT] date={0} mood={1} primary={2} backup2={3} backup3={4} verified={5} excluded={6}",
                    today, mood, primary.trackKey(), backup2.trackKey(), backup3.trackKey(),
                    verifiedDiscoveries.size(), excludedKeys.size());
            return slate;
        } catch (InsufficientCandidatesException ex) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-REC-INSUFFICIENT] date={0} mood={1} seeds={2} discovered={3} excluded={4} verified={5} eligibleSeeds={6} reason={7}",
                    today, mood, seedTracks.size(), discovered.size(), excludedKeys.size(),
                    verifiedDiscoveries.size(), eligibleSeeds.size(), LogDiagnostics.truncate(ex.getMessage()));
            throw ex;
        }
    }

    private List<DiscoveryCandidate> filterAndRankRaw(
            List<DiscoveryCandidate> discovered,
            Set<String> excludedKeys,
            MorningMood mood
    ) {
        Map<String, DiscoveryCandidate> unique = new LinkedHashMap<>();
        for (DiscoveryCandidate cand : discovered) {
            if (cand == null || AntiAiFilter.containsAiSlopSignal(cand)) {
                continue;
            }
            String key = TrackCandidate.normalizeKey(cand.artist(), cand.title());
            if (!excludedKeys.contains(key) && !unique.containsKey(key)) {
                unique.put(key, cand);
            }
        }

        List<DiscoveryCandidate> sorted = new ArrayList<>(unique.values());
        sorted.sort(Comparator.comparingDouble((DiscoveryCandidate c) -> scoreCandidate(c, mood)).reversed());
        return sorted;
    }

    private List<TrackCandidate> verifyCandidates(List<DiscoveryCandidate> rankedRaw) {
        List<TrackCandidate> verified = new ArrayList<>();
        String firstGenre = null;
        boolean hasSecondGenre = false;

        int attempts = 0;
        for (DiscoveryCandidate raw : rankedRaw) {
            if (attempts >= config.maxVerifiedFinalists()) {
                break;
            }
            attempts++;
            Optional<TrackCandidate> checked = antiAiFilter.verifyAndBuild(raw);
            if (checked.isEmpty()) {
                continue;
            }
            TrackCandidate candidate = checked.get();
            verified.add(candidate);
            if (firstGenre == null) {
                firstGenre = candidate.genreCluster();
            } else if (!firstGenre.equalsIgnoreCase(candidate.genreCluster())) {
                hasSecondGenre = true;
            }
            if (verified.size() >= 3 && hasSecondGenre) {
                break;
            }
        }
        return verified;
    }

    private static TrackCandidate pickPrimary(List<TrackCandidate> discoveries, List<TrackCandidate> seeds) {
        if (!discoveries.isEmpty()) {
            return discoveries.get(0);
        }
        if (!seeds.isEmpty()) {
            return seeds.get(0);
        }
        throw new InsufficientCandidatesException("No non-excluded verified discovery or seed candidates available for Pick #1");
    }

    private static TrackCandidate pickDifferentGenreBackup(
            TrackCandidate primary,
            List<TrackCandidate> discoveries,
            List<TrackCandidate> seeds
    ) {
        return findFirstMatching(discoveries, c -> isDistinctTrackAndGenre(c, primary))
                .or(() -> findFirstMatching(seeds, c -> isDistinctTrackAndGenre(c, primary)))
                .orElseThrow(() -> new InsufficientCandidatesException(
                        "Unable to find a Backup #2 candidate with genre different from '" + primary.genreCluster() + "'"
                ));
    }

    private static TrackCandidate pickComfortFallback(
            TrackCandidate primary,
            TrackCandidate backup2,
            List<TrackCandidate> seeds,
            List<TrackCandidate> discoveries
    ) {
        return findFirstMatching(seeds, c -> isDistinctTrack(c, primary) && isDistinctTrack(c, backup2))
                .or(() -> findFirstMatching(discoveries, c -> isDistinctTrack(c, primary) && isDistinctTrack(c, backup2)))
                .orElseThrow(() -> new InsufficientCandidatesException(
                        "Fewer than 3 unique valid tracks available after excluding cooldown/skipped tracks"
                ));
    }

    private TrackCandidate ensureYoutubeVideoId(TrackCandidate candidate) {
        if (candidate.youtubeVideoId().isPresent()) {
            return candidate;
        }
        Optional<String> cached = historyRepository.findCachedYoutubeVideoId(candidate.trackKey());
        if (cached.isPresent()) {
            return candidate.withYoutubeVideoId(cached.get());
        }
        if (videoIdResolver.isEmpty()) {
            return candidate;
        }
        return videoIdResolver.get()
                .resolveVideoId(candidate)
                .map(candidate::withYoutubeVideoId)
                .orElse(candidate);
    }

    /**
     * Scores a raw candidate using {@link MorningMood} tag affinity plus capped logarithmic listener proof.
     */
    static double scoreCandidate(DiscoveryCandidate candidate, MorningMood mood) {
        String descriptor = (candidate.genreCluster() + " " + candidate.reasonSummary()).toLowerCase(Locale.ROOT);
        List<String> preferredTags = mood == MorningMood.WEEKEND_CHILL ? CHILL_TAGS : UPBEAT_TAGS;

        double moodBonus = 0.0;
        for (String tag : preferredTags) {
            if (descriptor.contains(tag)) {
                moodBonus = 40.0;
                break;
            }
        }
        double listenerScore = Math.min(60.0, Math.log10(Math.max(10L, candidate.listenerCount())) * 10.0);
        return moodBonus + listenerScore;
    }

    private static Optional<TrackCandidate> findFirstMatching(
            List<TrackCandidate> pool,
            java.util.function.Predicate<TrackCandidate> predicate
    ) {
        for (TrackCandidate cand : pool) {
            if (predicate.test(cand)) {
                return Optional.of(cand);
            }
        }
        return Optional.empty();
    }

    private static boolean isDistinctTrack(TrackCandidate candidate, TrackCandidate other) {
        return !candidate.trackKey().equals(other.trackKey());
    }

    private static boolean isDistinctTrackAndGenre(TrackCandidate candidate, TrackCandidate primary) {
        return isDistinctTrack(candidate, primary)
                && !candidate.genreCluster().equalsIgnoreCase(primary.genreCluster());
    }
}
