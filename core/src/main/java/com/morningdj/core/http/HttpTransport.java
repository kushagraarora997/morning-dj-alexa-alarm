package com.morningdj.core.http;

import java.io.IOException;

/**
 * Minimal synchronous HTTP transport abstraction implemented by {@link JdkHttpTransport}
 * and easily faked in offline unit tests without reflection proxies.
 */
@FunctionalInterface
public interface HttpTransport {

    /**
     * Sends the given request synchronously and returns the raw HTTP response.
     */
    HttpResponseData send(HttpRequestData request) throws IOException, InterruptedException;
}
