package com.morningdj.core.youtube;

import java.io.IOException;

/**
 * Typed exception raised on non-2xx official YouTube Data API v3 responses, surfacing
 * HTTP status code, endpoint path, and Google API error {@code reason} (e.g., {@code quotaExceeded}).
 */
public final class YouTubeApiException extends IOException {

    private final int statusCode;
    private final String endpointPath;
    private final String apiReason;

    /**
     * Creates a structured YouTube API failure exception.
     */
    public YouTubeApiException(int statusCode, String endpointPath, String apiReason, String detailMessage) {
        super(buildMessage(statusCode, endpointPath, apiReason, detailMessage));
        this.statusCode = statusCode;
        this.endpointPath = endpointPath == null ? "" : endpointPath;
        this.apiReason = apiReason == null ? "" : apiReason;
    }

    public int statusCode() {
        return statusCode;
    }

    public String endpointPath() {
        return endpointPath;
    }

    public String apiReason() {
        return apiReason;
    }

    private static String buildMessage(int statusCode, String endpointPath, String apiReason, String detail) {
        StringBuilder sb = new StringBuilder("YouTube API HTTP ").append(statusCode);
        if (endpointPath != null && !endpointPath.isBlank()) {
            sb.append(" [").append(endpointPath).append("]");
        }
        if (apiReason != null && !apiReason.isBlank()) {
            sb.append(" reason=").append(apiReason);
        }
        if (detail != null && !detail.isBlank()) {
            sb.append(" detail=").append(detail);
        }
        return sb.toString();
    }
}
