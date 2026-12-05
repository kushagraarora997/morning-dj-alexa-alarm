package com.morningdj.core.aws;

import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.ssm.SsmClient;

import java.time.Duration;

/**
 * Constructs lean AWS SDK v2 clients using {@link UrlConnectionHttpClient} with short Lambda-safe timeouts.
 */
public final class AwsClientsFactory {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration SOCKET_TIMEOUT = Duration.ofSeconds(4);

    private AwsClientsFactory() {
    }

    /**
     * Creates a lightweight {@link DynamoDbClient} tuned for Java 21 SnapStart Lambdas.
     */
    public static DynamoDbClient createDynamoDbClient() {
        return DynamoDbClient.builder()
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(CONNECT_TIMEOUT)
                        .socketTimeout(SOCKET_TIMEOUT))
                .build();
    }

    /**
     * Creates a lightweight {@link SsmClient} tuned for Java 21 SnapStart Lambdas.
     */
    public static SsmClient createSsmClient() {
        return SsmClient.builder()
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(CONNECT_TIMEOUT)
                        .socketTimeout(SOCKET_TIMEOUT))
                .build();
    }
}
