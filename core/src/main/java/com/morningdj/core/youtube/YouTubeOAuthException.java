package com.morningdj.core.youtube;

/**
 * Thrown when YouTube OAuth 2.0 refresh or authorized API access fails (e.g., 7-day Testing-mode expiry).
 */
public final class YouTubeOAuthException extends RuntimeException {

    /**
     * Wraps an error description without exposing OAuth secrets or tokens.
     */
    public YouTubeOAuthException(String message) {
        super(message);
    }

    /**
     * Wraps an underlying transport/parse failure without exposing secrets.
     */
    public YouTubeOAuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
