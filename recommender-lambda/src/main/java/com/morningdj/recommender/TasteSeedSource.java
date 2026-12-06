package com.morningdj.recommender;

import com.morningdj.core.domain.TrackCandidate;

import java.io.IOException;
import java.util.List;

/**
 * Port loading verified playable seed tracks from the user's music library for nightly curation.
 */
@FunctionalInterface
public interface TasteSeedSource {

    /**
     * Loads curated seed tracks ready for discovery and comfort fallback selection.
     */
    List<TrackCandidate> loadSeedTracks() throws IOException;
}
