package com.morningdj.core.aws;

/**
 * Runtime exception wrapping DynamoDB SDK failures with table, operation, and partition key context
 * so CloudWatch stack traces pinpoint persistence issues immediately.
 */
public final class DynamoDbRepositoryException extends RuntimeException {

    private final String operation;
    private final String tableName;
    private final String partitionKey;

    /**
     * Creates a contextual repository failure.
     */
    public DynamoDbRepositoryException(
            String operation,
            String tableName,
            String partitionKey,
            Throwable cause
    ) {
        super("DynamoDB " + operation + " failed on table=" + tableName + " pk=" + partitionKey
                + (cause != null && cause.getMessage() != null ? " cause=" + cause.getMessage() : ""), cause);
        this.operation = operation;
        this.tableName = tableName;
        this.partitionKey = partitionKey;
    }

    public String operation() {
        return operation;
    }

    public String tableName() {
        return tableName;
    }

    public String partitionKey() {
        return partitionKey;
    }
}
