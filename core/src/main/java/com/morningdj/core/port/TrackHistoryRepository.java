package com.morningdj.core.port;

import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.TrackCandidate;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Persistence boundary for historical play/skip/save records and cached YouTube video IDs.
 */
public interface TrackHistoryRepository {

    /**
     * Returns normalized {@code trackKey}s that must be excluded from new slate selection because
     * they were either skipped previously or played/saved within {@code cooldownCutoff..now}.
     */
    Set<String> findExcludedTrackKeys(Instant cooldownCutoff);

    /**
     * Looks up a previously resolved YouTube video ID for {@code trackKey} to avoid redundant
     * 100-unit {@code search.list} quota calls.
     */
    Optional<String> findCachedYoutubeVideoId(String trackKey);

    /**
     * Records track playback or feedback outcome along with any newly resolved YouTube video ID.
     */
    void recordOutcome(
            TrackCandidate track,
            FeedbackAction action,
            Instant occurredAt,
            Optional<String> resolvedYoutubeVideoId
    );
}
