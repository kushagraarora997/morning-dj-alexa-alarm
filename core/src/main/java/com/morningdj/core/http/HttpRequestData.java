package com.morningdj.core.http;

import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable HTTP request value object decoupled from concrete transport implementations for fast unit testing.
 */
public record HttpRequestData(
        URI uri,
        String method,
        Map<String, String> headers,
        String body,
        Duration timeout
) {
    /**
     * Default per-request socket timeout tuned for AWS Lambda latency constraints.
     */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(4);

    /**
     * Validates mandatory URI/method fields and applies defensive immutability and default timeout.
     */
    public HttpRequestData {
        Objects.requireNonNull(uri, "uri must not be null");
        if (method == null || method.isBlank()) {
            throw new IllegalArgumentException("method must not be blank");
        }
        method = method.trim().toUpperCase();
        Map<String, String> safeHeaders = new LinkedHashMap<>();
        if (headers != null) {
            headers.forEach((key, value) -> {
                if (key != null && !key.isBlank() && value != null) {
                    safeHeaders.put(key.trim(), value);
                }
            });
        }
        headers = Collections.unmodifiableMap(safeHeaders);
        body = body == null ? "" : body;
        timeout = (timeout == null || timeout.isNegative() || timeout.isZero())
                ? DEFAULT_TIMEOUT
                : timeout;
    }

    /**
     * Builds an HTTP GET request.
     */
    public static HttpRequestData get(URI uri, Map<String, String> headers, Duration timeout) {
        return new HttpRequestData(uri, "GET", headers, "", timeout);
    }

    /**
     * Builds an HTTP POST request carrying a UTF-8 JSON payload.
     */
    public static HttpRequestData postJson(URI uri, String jsonBody, Duration timeout) {
        return new HttpRequestData(
                uri,
                "POST",
                Map.of("Content-Type", "application/json; charset=UTF-8", "Accept", "application/json"),
                jsonBody,
                timeout
        );
    }
}
