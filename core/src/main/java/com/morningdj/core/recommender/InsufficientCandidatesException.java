package com.morningdj.core.recommender;

/**
 * Thrown when discovery + verification + seed fallbacks yield fewer than 3 valid unique tracks
 * (or lack a different-genre Backup #2 candidate).
 */
public final class InsufficientCandidatesException extends RuntimeException {

    /**
     * Creates an exception explaining why today's 3-slot slate could not be constructed.
     */
    public InsufficientCandidatesException(String message) {
        super(message);
    }
}
