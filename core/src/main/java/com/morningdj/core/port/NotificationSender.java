package com.morningdj.core.port;

import com.morningdj.core.domain.TrackCandidate;

import java.util.Optional;

/**
 * User notification boundary for saved-song confirmations and operational alerts (e.g., OAuth expiry).
 */
public interface NotificationSender {

    /**
     * Non-throwing delivery outcome returned by notification implementations.
     */
    record NotificationResult(boolean delivered, int statusCode, String message) {
        public NotificationResult {
            message = message == null ? "" : message;
        }

        public static NotificationResult ok(int statusCode) {
            return new NotificationResult(true, statusCode, "OK");
        }

        public static NotificationResult failure(int statusCode, String message) {
            return new NotificationResult(false, statusCode, message);
        }
    }

    /**
     * Sends a formatted notification for a voice-saved morning track.
     */
    NotificationResult sendSavedSong(
            TrackCandidate savedTrack,
            String playlistName,
            Optional<String> resolvedVideoId
    );

    /**
     * Sends a high-signal operational alert when nightly ingestion/OAuth requires user attention.
     */
    NotificationResult sendOperationalAlert(String alertTitle, String details);
}
