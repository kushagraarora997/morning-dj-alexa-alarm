package com.morningdj.core.http;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResilientHttpClientTest {

    private static final URI TARGET = URI.create("https://example.test/api");

    @Test
    void retriesOn429WithCappedRetryAfterAndSucceeds() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        List<Duration> recordedSleeps = new ArrayList<>();
        RetryPolicy policy = new RetryPolicy(3, Duration.ofMillis(10), Duration.ofSeconds(1), recordedSleeps::add);

        ResilientHttpClient client = new ResilientHttpClient(request -> {
            int attempt = calls.incrementAndGet();
            if (attempt == 1) {
                return new HttpResponseData(429, Map.of("Retry-After", "5"), "rate limited");
            }
            return new HttpResponseData(200, Map.of(), "{\"ok\":true}");
        }, policy);

        HttpResponseData response = client.execute(HttpRequestData.get(TARGET, Map.of(), Duration.ofSeconds(2)));
        assertTrue(response.is2xx());
        assertEquals(2, calls.get());
        assertEquals(List.of(Duration.ofSeconds(1)), recordedSleeps);
    }

    @Test
    void retriesOnTransientIoExceptionUsingExponentialBackoffThenRethrows() {
        AtomicInteger calls = new AtomicInteger();
        List<Duration> recordedSleeps = new ArrayList<>();
        RetryPolicy policy = new RetryPolicy(3, Duration.ofMillis(10), Duration.ofMillis(100), recordedSleeps::add);

        ResilientHttpClient client = new ResilientHttpClient(request -> {
            calls.incrementAndGet();
            throw new IOException("connection reset");
        }, policy);

        assertThrows(IOException.class,
                () -> client.execute(HttpRequestData.get(TARGET, Map.of(), Duration.ofSeconds(2))));
        assertEquals(3, calls.get());
        assertEquals(List.of(Duration.ofMillis(10), Duration.ofMillis(20)), recordedSleeps);
    }

    @Test
    void doesNotRetryTerminal4xxResponses() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        List<Duration> recordedSleeps = new ArrayList<>();
        RetryPolicy policy = new RetryPolicy(3, Duration.ofMillis(10), Duration.ofSeconds(1), recordedSleeps::add);

        ResilientHttpClient client = new ResilientHttpClient(request -> {
            calls.incrementAndGet();
            return new HttpResponseData(400, Map.of(), "bad request");
        }, policy);

        HttpResponseData response = client.execute(HttpRequestData.postJson(TARGET, "{}", Duration.ofSeconds(2)));
        assertEquals(400, response.statusCode());
        assertEquals(1, calls.get());
        assertTrue(recordedSleeps.isEmpty());
    }

    @Test
    void preservesInterruptStatusWhenInterruptedDuringSend() {
        RetryPolicy policy = new RetryPolicy(2, Duration.ofMillis(10), Duration.ofSeconds(1), d -> {});
        ResilientHttpClient client = new ResilientHttpClient(request -> {
            throw new InterruptedException("interrupted");
        }, policy);

        try {
            assertThrows(IOException.class,
                    () -> client.execute(HttpRequestData.get(TARGET, Map.of(), Duration.ofSeconds(2))));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            // Clear interrupt status so other tests are unaffected
            Thread.interrupted();
        }
    }

    @Test
    void sanitizesNullOrBlankHttpHeadersInHttpRequestData() {
        Map<String, String> dirtyHeaders = new HashMap<>();
        dirtyHeaders.put(null, "ignored");
        dirtyHeaders.put("   ", "ignored-blank");
        dirtyHeaders.put("Accept", null);
        dirtyHeaders.put(" User-Agent ", "MorningDJ/1.0");

        HttpRequestData request = HttpRequestData.get(TARGET, dirtyHeaders, Duration.ofSeconds(2));
        assertEquals(Map.of("User-Agent", "MorningDJ/1.0"), request.headers());
    }
}
