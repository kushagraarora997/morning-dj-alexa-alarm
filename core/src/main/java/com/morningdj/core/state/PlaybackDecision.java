package com.morningdj.core.state;

import com.morningdj.core.domain.PlaybackToken;
import com.morningdj.core.domain.TrackCandidate;

import java.util.Objects;

/**
 * Pure domain decision produced by {@link SlotTransitionStateMachine} telling the Alexa handler
 * which {@code AudioPlayer} directive (if any) to emit.
 */
public sealed interface PlaybackDecision
        permits PlaybackDecision.PlayTrack,
                PlaybackDecision.EnqueueLoop,
                PlaybackDecision.KeepPlaying,
                PlaybackDecision.StopPlayback {

    /**
     * Terminal reasons explaining why playback should stop or not start.
     */
    enum StopReason {
        MAX_LOOPS_REACHED,
        SLOTS_EXHAUSTED,
        PLAYBACK_FAILED_EXHAUSTED,
        NO_SLATE_AVAILABLE
    }

    /**
     * Start playing {@code track} immediately ({@code AudioPlayer.Play} with {@code REPLACE_ALL}).
     */
    record PlayTrack(
            TrackCandidate track,
            PlaybackToken token,
            boolean fromFallbackSlate
    ) implements PlaybackDecision {
        public PlayTrack {
            Objects.requireNonNull(track, "track must not be null");
            Objects.requireNonNull(token, "token must not be null");
        }
    }

    /**
     * Enqueue the next 30-second preview loop ({@code AudioPlayer.Play} with {@code ENQUEUE}).
     */
    record EnqueueLoop(
            TrackCandidate track,
            PlaybackToken nextToken,
            PlaybackToken expectedPreviousToken
    ) implements PlaybackDecision {
        public EnqueueLoop {
            Objects.requireNonNull(track, "track must not be null");
            Objects.requireNonNull(nextToken, "nextToken must not be null");
            Objects.requireNonNull(expectedPreviousToken, "expectedPreviousToken must not be null");
        }
    }

    /**
     * Keep current audio playing without issuing an {@code AudioPlayer} directive (e.g., voice save).
     */
    record KeepPlaying(TrackCandidate track) implements PlaybackDecision {
        public KeepPlaying {
            Objects.requireNonNull(track, "track must not be null");
        }
    }

    /**
     * Stop or decline playback for a well-defined reason.
     */
    record StopPlayback(StopReason reason) implements PlaybackDecision {
        public StopPlayback {
            Objects.requireNonNull(reason, "reason must not be null");
        }
    }
}
