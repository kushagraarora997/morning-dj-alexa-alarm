package com.morningdj.recommender;

import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.domain.TrackSlot;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.recommender.RecommenderEngine;
import com.morningdj.core.recommender.RecommenderEngine.GenerationResult;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.youtube.YouTubeOAuthException;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Coordinates nightly Morning DJ slate generation: loads playable taste seeds, invokes
 * {@link RecommenderEngine#generateAndPersistTodaySlate(List)}, and dispatches Telegram
 * operational alerts whenever a fatal pipeline or credential error prevents wake-up curation.
 */
public final class RecommenderOrchestrator {

    /**
     * Structured outcome returned to AWS Lambda callers / EventBridge logs.
     */
    public record NightlyRunResult(
            LocalDate slateDate,
            boolean newlyGenerated,
            int seedCount,
            String primaryTrackKey,
            String backup2TrackKey,
            String backup3TrackKey
    ) {
    }

    private static final System.Logger LOGGER = System.getLogger(RecommenderOrchestrator.class.getName());

    private final TasteSeedSource seedSource;
    private final RecommenderEngine engine;
    private final NotificationSender notificationSender;

    /**
     * Creates an orchestrator with explicit seed reader, engine, and alert notifier.
     */
    public RecommenderOrchestrator(
            TasteSeedSource seedSource,
            RecommenderEngine engine,
            NotificationSender notificationSender
    ) {
        this.seedSource = Objects.requireNonNull(seedSource, "seedSource must not be null");
        this.engine = Objects.requireNonNull(engine, "engine must not be null");
        this.notificationSender = Objects.requireNonNull(notificationSender, "notificationSender must not be null");
    }

    /**
     * Executes one nightly recommendation run and propagates fatal errors after alerting the user.
     */
    public NightlyRunResult runNightly(String triggerSource) {
        String source = (triggerSource == null || triggerSource.isBlank()) ? "scheduled" : triggerSource.trim();
        LOGGER.log(System.Logger.Level.INFO, "[MDJ-RECOMMENDER-START] trigger={0}", source);

        try {
            List<TrackCandidate> seeds = seedSource.loadSeedTracks();
            if (seeds.isEmpty()) {
                throw new IllegalStateException("No playable YouTube Music seed tracks resolved from library");
            }

            GenerationResult result = engine.generateAndPersistTodaySlate(seeds);
            DailySlate slate = result.slate();
            String primaryKey = slate.slotState(TrackSlot.PRIMARY).track().trackKey();
            String backup2Key = slate.slotState(TrackSlot.BACKUP_2).track().trackKey();
            String backup3Key = slate.slotState(TrackSlot.BACKUP_3).track().trackKey();

            LOGGER.log(System.Logger.Level.INFO,
                    "[MDJ-RECOMMENDER-DONE] date={0} newlyGenerated={1} seeds={2} primary={3} backup2={4} backup3={5}",
                    slate.date(), result.newlyGenerated(), seeds.size(), primaryKey, backup2Key, backup3Key);
            return new NightlyRunResult(
                    slate.date(),
                    result.newlyGenerated(),
                    seeds.size(),
                    primaryKey,
                    backup2Key,
                    backup3Key
            );
        } catch (YouTubeOAuthException ex) {
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-RECOMMENDER-OAUTH-ERROR] trigger={0} detail={1}",
                    source, LogDiagnostics.describeException(ex));
            throw ex;
        } catch (Exception ex) {
            String summary = LogDiagnostics.describeException(ex);
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-RECOMMENDER-FAILED] trigger={0} error={1}",
                    source, summary);
            notificationSender.sendOperationalAlert(
                    "Morning DJ Nightly Curation Failed",
                    "Trigger: " + source + "\nError: " + summary
            );
            if (ex instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            throw new IllegalStateException("Nightly Morning DJ curation failed: " + summary, ex);
        }
    }
}
