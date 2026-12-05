package com.morningdj.core.aws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.port.SlateRepository;
import com.morningdj.core.port.TrackHistoryRepository;
import com.morningdj.core.util.LogDiagnostics;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Single-table AWS DynamoDB implementation of both {@link SlateRepository} and {@link TrackHistoryRepository},
 * designed for Provisioned capacity (`5 RCU / 5 WCU`) inside the AWS Always Free Tier:
 *
 * <ul>
 *   <li>Daily slate item: {@code PK = SLATE#yyyy-MM-dd}, {@code SK = METADATA}</li>
 *   <li>Fast cold-start pointer: {@code PK = SLATE#LATEST}, {@code SK = METADATA} (zero {@code Scan})</li>
 *   <li>Track history item: {@code PK = HISTORY}, {@code SK = <trackKey>} (paginated {@code Query}, zero {@code Scan})</li>
 * </ul>
 */
public final class DynamoDbTrackRepository implements SlateRepository, TrackHistoryRepository {

    public static final String DEFAULT_TABLE_NAME = "MorningDj";
    static final String PK_LATEST = "SLATE#LATEST";
    static final String PK_HISTORY = "HISTORY";
    static final String SK_METADATA = "METADATA";

    private static final System.Logger LOGGER = System.getLogger(DynamoDbTrackRepository.class.getName());

    private final DynamoTableClient tableClient;
    private final String tableName;
    private final Clock clock;
    private final DynamoDbSlateCodec slateCodec;

    /**
     * Creates a repository wired to {@link #DEFAULT_TABLE_NAME} or an explicit table name.
     */
    public DynamoDbTrackRepository(
            DynamoTableClient tableClient,
            String tableName,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.tableClient = Objects.requireNonNull(tableClient, "tableClient must not be null");
        this.tableName = (tableName == null || tableName.isBlank()) ? DEFAULT_TABLE_NAME : tableName.trim();
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.slateCodec = new DynamoDbSlateCodec(Objects.requireNonNull(objectMapper, "objectMapper must not be null"));
    }

    @Override
    public Optional<DailySlate> findByDate(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return getSlateByPk(slatePk(date));
    }

    @Override
    public Optional<DailySlate> findLatestSlate() {
        return getSlateByPk(PK_LATEST);
    }

    @Override
    public boolean saveIfAbsent(DailySlate slate) {
        Objects.requireNonNull(slate, "slate must not be null");
        Instant now = clock.instant();
        String pk = slatePk(slate.date());
        try {
            executeDdb("saveIfAbsent", pk, () -> tableClient.putItem(PutItemRequest.builder()
                    .tableName(tableName)
                    .item(slateCodec.toItem(pk, slate, now))
                    .conditionExpression("attribute_not_exists(PK)")
                    .build()));
        } catch (ConditionalCheckFailedException alreadyPresent) {
            LOGGER.log(System.Logger.Level.INFO,
                    "[MDJ-DDB-IDEMPOTENT] Slate already present table={0} pk={1}", tableName, pk);
            return false;
        }

        updateLatestPointerIfCurrentOrNewer(slate, now);
        return true;
    }

    @Override
    public void update(DailySlate slate) {
        Objects.requireNonNull(slate, "slate must not be null");
        Instant now = clock.instant();
        String pk = slatePk(slate.date());
        executeDdb("updateSlate", pk, () -> tableClient.putItem(PutItemRequest.builder()
                .tableName(tableName)
                .item(slateCodec.toItem(pk, slate, now))
                .build()));
        updateLatestPointerIfCurrentOrNewer(slate, now);
    }

    @Override
    public Set<String> findExcludedTrackKeys(Instant cooldownCutoff) {
        Objects.requireNonNull(cooldownCutoff, "cooldownCutoff must not be null");
        long cutoffMillis = cooldownCutoff.toEpochMilli();
        Set<String> excluded = new LinkedHashSet<>();

        Map<String, AttributeValue> exclusiveStartKey = null;
        do {
            QueryRequest.Builder queryBuilder = QueryRequest.builder()
                    .tableName(tableName)
                    .keyConditionExpression("PK = :pk")
                    .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS(PK_HISTORY)));
            if (exclusiveStartKey != null && !exclusiveStartKey.isEmpty()) {
                queryBuilder.exclusiveStartKey(exclusiveStartKey);
            }

            QueryResponse response = executeDdb("queryHistory", PK_HISTORY,
                    () -> tableClient.query(queryBuilder.build()));
            for (Map<String, AttributeValue> item : response.items()) {
                String trackKey = stringAttr(item, "SK");
                if (trackKey.isBlank()) {
                    continue;
                }
                String lastOutcome = stringAttr(item, "lastOutcome");
                long lastPlayedMillis = longAttr(item, "lastPlayedAtEpochMillis");
                if (FeedbackAction.SKIPPED.name().equals(lastOutcome) || lastPlayedMillis >= cutoffMillis) {
                    excluded.add(trackKey);
                }
            }
            exclusiveStartKey = response.hasLastEvaluatedKey() ? response.lastEvaluatedKey() : null;
        } while (exclusiveStartKey != null && !exclusiveStartKey.isEmpty());

        return excluded;
    }

    @Override
    public Optional<String> findCachedYoutubeVideoId(String trackKey) {
        if (trackKey == null || trackKey.isBlank()) {
            return Optional.empty();
        }
        String trimmedKey = trackKey.trim();
        GetItemResponse response = executeDdb("findCachedYoutubeVideoId", PK_HISTORY + "#" + trimmedKey,
                () -> tableClient.getItem(GetItemRequest.builder()
                        .tableName(tableName)
                        .key(Map.of(
                                "PK", AttributeValue.fromS(PK_HISTORY),
                                "SK", AttributeValue.fromS(trimmedKey)
                        ))
                        .build()));
        if (!response.hasItem()) {
            return Optional.empty();
        }
        String videoId = stringAttr(response.item(), "youtubeVideoId");
        return videoId.isBlank() ? Optional.empty() : Optional.of(videoId);
    }

    @Override
    public void recordOutcome(
            TrackCandidate track,
            FeedbackAction action,
            Instant occurredAt,
            Optional<String> resolvedYoutubeVideoId
    ) {
        Objects.requireNonNull(track, "track must not be null");
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        Objects.requireNonNull(resolvedYoutubeVideoId, "resolvedYoutubeVideoId must not be null");

        List<String> setClauses = new ArrayList<>();
        setClauses.add("title = :title");
        setClauses.add("artist = :artist");
        setClauses.add("lastOutcome = :outcome");
        setClauses.add("lastPlayedAtEpochMillis = :ts");

        Map<String, AttributeValue> values = new LinkedHashMap<>();
        values.put(":title", AttributeValue.fromS(track.title()));
        values.put(":artist", AttributeValue.fromS(track.artist()));
        values.put(":outcome", AttributeValue.fromS(action.name()));
        values.put(":ts", AttributeValue.fromN(Long.toString(occurredAt.toEpochMilli())));

        Optional<String> videoId = resolvedYoutubeVideoId
                .filter(id -> !id.isBlank())
                .or(track::youtubeVideoId);
        if (videoId.isPresent()) {
            setClauses.add("youtubeVideoId = :ytId");
            values.put(":ytId", AttributeValue.fromS(videoId.get().trim()));
        }

        List<String> addClauses = new ArrayList<>();
        values.put(":one", AttributeValue.fromN("1"));
        if (action == FeedbackAction.PLAYED) {
            addClauses.add("playCount :one");
        } else if (action == FeedbackAction.SKIPPED) {
            addClauses.add("skipCount :one");
        } else if (action == FeedbackAction.SAVED) {
            addClauses.add("saveCount :one");
        }

        StringBuilder expr = new StringBuilder("SET ").append(String.join(", ", setClauses));
        if (!addClauses.isEmpty()) {
            expr.append(" ADD ").append(String.join(", ", addClauses));
        }

        executeDdb("recordOutcome", PK_HISTORY + "#" + track.trackKey(),
                () -> tableClient.updateItem(UpdateItemRequest.builder()
                        .tableName(tableName)
                        .key(Map.of(
                                "PK", AttributeValue.fromS(PK_HISTORY),
                                "SK", AttributeValue.fromS(track.trackKey())
                        ))
                        .updateExpression(expr.toString())
                        .expressionAttributeValues(values)
                        .build()));
    }

    private Optional<DailySlate> getSlateByPk(String pk) {
        GetItemResponse response = executeDdb("getSlate", pk, () -> tableClient.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(
                        "PK", AttributeValue.fromS(pk),
                        "SK", AttributeValue.fromS(SK_METADATA)
                ))
                .build()));
        if (!response.hasItem()) {
            return Optional.empty();
        }
        return slateCodec.fromItem(response.item());
    }

    private void updateLatestPointerIfCurrentOrNewer(DailySlate slate, Instant updatedAt) {
        try {
            executeDdb("updateLatestPointer", PK_LATEST, () -> tableClient.putItem(PutItemRequest.builder()
                    .tableName(tableName)
                    .item(slateCodec.toItem(PK_LATEST, slate, updatedAt))
                    .conditionExpression("attribute_not_exists(slateDate) OR slateDate <= :d")
                    .expressionAttributeValues(Map.of(":d", AttributeValue.fromS(slate.date().toString())))
                    .build()));
        } catch (ConditionalCheckFailedException newerSlateAlreadyLatest) {
            // Preserve newer SLATE#LATEST pointer when updating an older historical slate
        }
    }

    private <T> T executeDdb(String operation, String pk, Supplier<T> action) {
        try {
            return action.get();
        } catch (ConditionalCheckFailedException expectedCondition) {
            throw expectedCondition;
        } catch (DynamoDbException ex) {
            String errorCode = ex.awsErrorDetails() != null ? ex.awsErrorDetails().errorCode() : "";
            LOGGER.log(System.Logger.Level.ERROR,
                    "[MDJ-DDB-ERROR] op={0} table={1} pk={2} status={3} awsError={4} err={5}",
                    operation, tableName, pk, ex.statusCode(), errorCode, LogDiagnostics.describeException(ex));
            throw new DynamoDbRepositoryException(operation, tableName, pk, ex);
        }
    }

    static String slatePk(LocalDate date) {
        return "SLATE#" + date;
    }

    private static String stringAttr(Map<String, AttributeValue> item, String key) {
        AttributeValue val = item.get(key);
        return val != null && val.s() != null ? val.s() : "";
    }

    private static long longAttr(Map<String, AttributeValue> item, String key) {
        AttributeValue val = item.get(key);
        if (val == null || val.n() == null || val.n().isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(val.n().trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }
}
