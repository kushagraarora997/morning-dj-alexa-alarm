package com.morningdj.core.port;

import com.morningdj.core.domain.MorningMood;
import com.morningdj.core.domain.TrackCandidate;

import java.util.List;

/**
 * Strategy port for external music discovery sources (Last.fm, ListenBrainz, MusicBrainz).
 */
public interface MusicDiscoveryProvider {

    /**
     * Raw track recommendation discovered before preview resolution and anti-AI verification.
     */
    record DiscoveryCandidate(
            String title,
            String artist,
            String album,
            String genreCluster,
            String reasonSummary,
            long listenerCount,
            String sourceName
    ) {
        public DiscoveryCandidate {
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("title must not be blank");
            }
            if (artist == null || artist.isBlank()) {
                throw new IllegalArgumentException("artist must not be blank");
            }
            album = album == null ? "" : album.trim();
            genreCluster = (genreCluster == null || genreCluster.isBlank()) ? "general" : genreCluster.trim();
            reasonSummary = reasonSummary == null ? "" : reasonSummary.trim();
            listenerCount = Math.max(0L, listenerCount);
            sourceName = (sourceName == null || sourceName.isBlank()) ? "unknown" : sourceName.trim();
            title = title.trim();
            artist = artist.trim();
        }
    }

    /**
     * Discovers up to {@code limit} real-artist candidate tracks inspired by {@code seedTracks} and {@code mood}.
     */
    List<DiscoveryCandidate> discoverCandidates(
            List<TrackCandidate> seedTracks,
            MorningMood mood,
            int limit
    );
}
