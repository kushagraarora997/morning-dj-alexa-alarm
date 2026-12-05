package com.morningdj.core.aws;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

import java.util.Objects;

/**
 * Minimal single-table DynamoDB operations port wrapping AWS SDK v2 {@link DynamoDbClient}
 * so repositories stay directly unit-testable with an offline in-memory fake table.
 */
public interface DynamoTableClient {

    GetItemResponse getItem(GetItemRequest request);

    PutItemResponse putItem(PutItemRequest request);

    QueryResponse query(QueryRequest request);

    UpdateItemResponse updateItem(UpdateItemRequest request);

    /**
     * Wraps a real AWS SDK v2 {@link DynamoDbClient}.
     */
    static DynamoTableClient usingSdkClient(DynamoDbClient client) {
        Objects.requireNonNull(client, "client must not be null");
        return new DynamoTableClient() {
            @Override
            public GetItemResponse getItem(GetItemRequest request) {
                return client.getItem(request);
            }

            @Override
            public PutItemResponse putItem(PutItemRequest request) {
                return client.putItem(request);
            }

            @Override
            public QueryResponse query(QueryRequest request) {
                return client.query(request);
            }

            @Override
            public UpdateItemResponse updateItem(UpdateItemRequest request) {
                return client.updateItem(request);
            }
        };
    }
}
