package com.morningdj.core.http;

import com.morningdj.core.util.LogDiagnostics;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

/**
 * Shared HTTP client enforcing bounded retries on transient {@code 429} / {@code 5xx} responses
 * and {@link IOException}s while immediately surfacing terminal {@code 4xx} errors and logging
 * secret-redacted diagnostic context.
 */
public final class ResilientHttpClient {

    private static final System.Logger LOGGER = System.getLogger(ResilientHttpClient.class.getName());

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

        String safeUri = LogDiagnostics.sanitizeUri(request.uri());
        IOException lastIoError = null;
        for (int attempt = 1; attempt <= retryPolicy.maxAttempts(); attempt++) {
            boolean hasRemainingAttempts = attempt < retryPolicy.maxAttempts();
            try {
                HttpResponseData response = transport.send(request);
                if (!isRetryableStatus(response.statusCode()) || !hasRemainingAttempts) {
                    if (isRetryableStatus(response.statusCode())) {
                        LOGGER.log(System.Logger.Level.WARNING,
                                "[MDJ-HTTP-EXHAUSTED] {0} {1} returned retryable status={2} on final attempt={3}/{4}",
                                request.method(), safeUri, response.statusCode(), attempt, retryPolicy.maxAttempts());
                    }
                    return response;
                }
                Duration delay = computeDelay(response, attempt);
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-HTTP-RETRY] {0} {1} status={2} attempt={3}/{4} retryInMs={5}",
                        request.method(), safeUri, response.statusCode(), attempt, retryPolicy.maxAttempts(), delay.toMillis());
                sleepQuietly(delay);
            } catch (IOException ex) {
                lastIoError = ex;
                if (!hasRemainingAttempts) {
                    LOGGER.log(System.Logger.Level.ERROR,
                            "[MDJ-HTTP-IO-FAILED] {0} {1} exhausted attempt={2}/{3} err={4}",
                            request.method(), safeUri, attempt, retryPolicy.maxAttempts(), LogDiagnostics.describeException(ex));
                    throw ex;
                }
                Duration delay = retryPolicy.backoffForAttempt(attempt);
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-HTTP-IO-RETRY] {0} {1} attempt={2}/{3} retryInMs={4} err={5}",
                        request.method(), safeUri, attempt, retryPolicy.maxAttempts(), delay.toMillis(), LogDiagnostics.describeException(ex));
                sleepQuietly(delay);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-HTTP-INTERRUPTED] {0} {1} attempt={2}",
                        request.method(), safeUri, attempt);
                throw new IOException("HTTP request interrupted [" + request.method() + " " + safeUri + "]", ex);
            }
        }
        throw lastIoError != null ? lastIoError : new IOException("HTTP request exhausted retry attempts [" + safeUri + "]");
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
