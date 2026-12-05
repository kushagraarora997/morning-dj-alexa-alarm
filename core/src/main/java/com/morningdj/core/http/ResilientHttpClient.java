package com.morningdj.core.http;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

/**
 * Shared HTTP client enforcing bounded retries on transient {@code 429} / {@code 5xx} responses
 * and {@link IOException}s while immediately surfacing terminal {@code 4xx} errors.
 */
public final class ResilientHttpClient {

    private final HttpTransport transport;
    private final RetryPolicy retryPolicy;

    /**
     * Creates a client backed by {@link JdkHttpTransport} and {@link RetryPolicy#defaultPolicy()}.
     */
    public ResilientHttpClient() {
        this(new JdkHttpTransport(), RetryPolicy.defaultPolicy());
    }

    /**
     * Creates a client with explicit transport and retry policy (useful for deterministic unit tests).
     */
    public ResilientHttpClient(HttpTransport transport, RetryPolicy retryPolicy) {
        this.transport = Objects.requireNonNull(transport, "transport must not be null");
        this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy must not be null");
    }

    /**
     * Executes {@code request} with bounded retries on transient failures.
     */
    public HttpResponseData execute(HttpRequestData request) throws IOException {
        Objects.requireNonNull(request, "request must not be null");

        IOException lastIoError = null;
        for (int attempt = 1; attempt <= retryPolicy.maxAttempts(); attempt++) {
            boolean hasRemainingAttempts = attempt < retryPolicy.maxAttempts();
            try {
                HttpResponseData response = transport.send(request);
                if (!isRetryableStatus(response.statusCode()) || !hasRemainingAttempts) {
                    return response;
                }
                sleepQuietly(computeDelay(response, attempt));
            } catch (IOException ex) {
                lastIoError = ex;
                if (!hasRemainingAttempts) {
                    throw ex;
                }
                sleepQuietly(retryPolicy.backoffForAttempt(attempt));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException("HTTP request interrupted", ex);
            }
        }
        throw lastIoError != null ? lastIoError : new IOException("HTTP request exhausted retry attempts");
    }

    private Duration computeDelay(HttpResponseData response, int attempt) {
        Duration fallback = retryPolicy.backoffForAttempt(attempt);
        return response.headerIgnoreCase("retry-after")
                .map(String::trim)
                .map(raw -> parseRetryAfterSeconds(raw, retryPolicy.maxBackoff()))
                .orElse(fallback);
    }

    private static Duration parseRetryAfterSeconds(String raw, Duration cap) {
        try {
            long seconds = Long.parseLong(raw);
            if (seconds <= 0) {
                return Duration.ZERO;
            }
            Duration requested = Duration.ofSeconds(seconds);
            return requested.compareTo(cap) > 0 ? cap : requested;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void sleepQuietly(Duration delay) throws IOException {
        if (delay == null || delay.isZero() || delay.isNegative()) {
            return;
        }
        try {
            retryPolicy.sleeper().sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Retry backoff interrupted", ex);
        }
    }

    private static boolean isRetryableStatus(int statusCode) {
        return statusCode == 429 || (statusCode >= 500 && statusCode < 600);
    }
}
