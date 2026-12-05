package com.morningdj.core.http;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Immutable HTTP response value object with normalized lowercase header lookup.
 */
public record HttpResponseData(
        int statusCode,
        Map<String, String> headers,
        String body
) {
    /**
     * Normalizes header names to lowercase for case-insensitive lookups (e.g., {@code retry-after}).
     */
    public HttpResponseData {
        Map<String, String> normalized = new LinkedHashMap<>();
        if (headers != null) {
            headers.forEach((k, v) -> {
                if (k != null && v != null) {
                    normalized.put(k.toLowerCase(Locale.ROOT), v);
                }
            });
        }
        headers = Collections.unmodifiableMap(normalized);
        body = body == null ? "" : body;
    }

    /**
     * Returns true when status is in the {@code 200..299} range.
     */
    public boolean is2xx() {
        return statusCode >= 200 && statusCode < 300;
    }

    /**
     * Looks up a response header case-insensitively.
     */
    public Optional<String> headerIgnoreCase(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(headers.get(name.toLowerCase(Locale.ROOT)));
    }
}
