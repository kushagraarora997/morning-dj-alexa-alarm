package com.morningdj.core.http;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * {@link HttpTransport} backed by Java 21's standard {@link HttpClient}.
 */
public final class JdkHttpTransport implements HttpTransport {

    private final HttpClient delegate;

    /**
     * Builds a default transport with a 3-second TCP connect timeout.
     */
    public JdkHttpTransport() {
        this(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
    }

    /**
     * Wraps a caller-supplied {@link HttpClient}.
     */
    public JdkHttpTransport(HttpClient delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
    }

    @Override
    public HttpResponseData send(HttpRequestData request) throws IOException, InterruptedException {
        Objects.requireNonNull(request, "request must not be null");
        HttpRequest.Builder builder = HttpRequest.newBuilder(request.uri())
                .timeout(request.timeout());

        request.headers().forEach(builder::header);

        HttpRequest.BodyPublisher publisher = requiresBody(request.method())
                ? HttpRequest.BodyPublishers.ofString(request.body(), StandardCharsets.UTF_8)
                : HttpRequest.BodyPublishers.noBody();
        builder.method(request.method(), publisher);

        HttpResponse<String> response = delegate.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        Map<String, String> flatHeaders = new LinkedHashMap<>();
        response.headers().map().forEach((name, values) -> {
            if (name != null && values != null && !values.isEmpty()) {
                flatHeaders.put(name, String.join(", ", values));
            }
        });
        return new HttpResponseData(response.statusCode(), flatHeaders, response.body());
    }

    private static boolean requiresBody(String method) {
        return "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method);
    }
}
