package com.morningdj.core.aws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.domain.TrackSlot;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DynamoDbTrackRepositoryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-12-05T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void saveIfAbsentIsIdempotentAndLatestPointerPreservesNewerSlateOnHistoricalUpdate() {
        InMemoryDynamoTableClient fakeClient = new InMemoryDynamoTableClient(2);
        DynamoDbTrackRepository repo = new DynamoDbTrackRepository(fakeClient, null, MAPPER, CLOCK);

        LocalDate dec4 = LocalDate.of(2026, 12, 4);
        LocalDate dec5 = LocalDate.of(2026, 12, 5);

        DailySlate dec4Slate = sampleSlate(dec4, "Old Track", "old-yt");
        assertTrue(repo.saveIfAbsent(dec4Slate));
        assertEquals(dec4Slate, repo.findByDate(dec4).orElseThrow());
        assertEquals(dec4Slate, repo.findLatestSlate().orElseThrow());

        DailySlate dec5Slate = sampleSlate(dec5, "Today Track", "today-yt");
        assertTrue(repo.saveIfAbsent(dec5Slate));
        // Duplicate save on same date returns false and keeps existing slate intact
        assertFalse(repo.saveIfAbsent(dec5Slate.markActiveSaved()));
        assertEquals(FeedbackAction.NONE, repo.findByDate(dec5).orElseThrow().activeState().feedback());
        assertEquals(dec5, repo.findLatestSlate().orElseThrow().date());

        // Updating dec5 moves active state & updates SLATE#LATEST atomically
        DailySlate updatedDec5 = dec5Slate.markActiveSaved();
        repo.update(updatedDec5);
        assertEquals(FeedbackAction.SAVED, repo.findLatestSlate().orElseThrow().activeState().feedback());

        // Updating historical dec4 saves dec4 cleanly without regressing SLATE#LATEST back to dec4
        repo.update(dec4Slate.skipActiveAndSwitchTo(TrackSlot.BACKUP_2));
        assertEquals(TrackSlot.BACKUP_2, repo.findByDate(dec4).orElseThrow().activeSlot());
        assertEquals(dec5, repo.findLatestSlate().orElseThrow().date());
    }

    @Test
    void recordsHistoryOutcomesPaginatesCooldownExclusionsAndCachesYoutubeId() {
        InMemoryDynamoTableClient fakeClient = new InMemoryDynamoTableClient(1);
        DynamoDbTrackRepository repo = new DynamoDbTrackRepository(fakeClient, "CustomTable", MAPPER, CLOCK);

        TrackCandidate recentPlayed = TrackCandidate.of(
                "Midnight City",
                "M83",
                "Hurry Up",
                "synth-pop",
                "Recent",
                PreviewReference.of(PreviewProvider.ITUNES, "101", "https://audio-ssl.itunes.apple.com/101.m4a"),
                null
        );
        TrackCandidate oldSkipped = TrackCandidate.of(
                "Old Bad Song",
                "Skipped Artist",
                "Album",
                "rock",
                "Skipped",
                PreviewReference.of(PreviewProvider.ITUNES, "102", "https://audio-ssl.itunes.apple.com/102.m4a"),
                null
        );
        TrackCandidate oldPlayedEligible = TrackCandidate.of(
                "Classic Track",
                "Old Band",
                "Album",
                "folk",
                "Eligible",
                PreviewReference.of(PreviewProvider.ITUNES, "103", "https://audio-ssl.itunes.apple.com/103.m4a"),
                "yt-classic"
        );

        repo.recordOutcome(recentPlayed, FeedbackAction.PLAYED, NOW.minusSeconds(3600), Optional.of("yt-101"));
        repo.recordOutcome(recentPlayed, FeedbackAction.SAVED, NOW, Optional.empty());
        repo.recordOutcome(oldSkipped, FeedbackAction.SKIPPED, NOW.minusSeconds(90L * 86400), Optional.empty());
        repo.recordOutcome(oldPlayedEligible, FeedbackAction.PLAYED, NOW.minusSeconds(45L * 86400), Optional.empty());

        // yt-101 stays cached even after a subsequent SAVED update passed Optional.empty()
        assertEquals(Optional.of("yt-101"), repo.findCachedYoutubeVideoId(recentPlayed.trackKey()));
        assertEquals(Optional.of("yt-classic"), repo.findCachedYoutubeVideoId(oldPlayedEligible.trackKey()));
        assertTrue(repo.findCachedYoutubeVideoId("missing::track").isEmpty());

        Set<String> excluded = repo.findExcludedTrackKeys(NOW.minusSeconds(30L * 86400));
        assertTrue(excluded.contains(recentPlayed.trackKey()));
        assertTrue(excluded.contains(oldSkipped.trackKey()));
        assertFalse(excluded.contains(oldPlayedEligible.trackKey()));
    }

    @Test
    void returnsEmptyGracefullyOnCorruptedDynamoItem() {
        InMemoryDynamoTableClient fakeClient = new InMemoryDynamoTableClient(10);
        fakeClient.putItem(PutItemRequest.builder()
                .tableName(DynamoDbTrackRepository.DEFAULT_TABLE_NAME)
                .item(Map.of(
                        "PK", AttributeValue.fromS(DynamoDbTrackRepository.PK_LATEST),
                        "SK", AttributeValue.fromS(DynamoDbTrackRepository.SK_METADATA),
                        "slateDate", AttributeValue.fromS("not-a-date"),
                        "activeSlot", AttributeValue.fromS("PRIMARY"),
                        "slotsJson", AttributeValue.fromS("{broken json")
                ))
                .build());

        DynamoDbTrackRepository repo = new DynamoDbTrackRepository(fakeClient, null, MAPPER, CLOCK);
        assertTrue(repo.findLatestSlate().isEmpty());
    }

    @Test
    void wrapsDynamoDbSdkExceptionsWithOperationTableAndPartitionKeyContext() {
        DynamoTableClient failingClient = new DynamoTableClient() {
            @Override
            public GetItemResponse getItem(GetItemRequest request) {
                throw DynamoDbException.builder()
                        .statusCode(400)
                        .awsErrorDetails(AwsErrorDetails.builder()
                                .errorCode("ResourceNotFoundException")
                                .errorMessage("Requested resource not found")
                                .build())
                        .message("Requested resource not found")
                        .build();
            }

            @Override
            public PutItemResponse putItem(PutItemRequest request) {
                return PutItemResponse.builder().build();
            }

            @Override
            public QueryResponse query(QueryRequest request) {
                return QueryResponse.builder().build();
            }

            @Override
            public UpdateItemResponse updateItem(UpdateItemRequest request) {
                return UpdateItemResponse.builder().build();
            }
        };

        DynamoDbTrackRepository repo = new DynamoDbTrackRepository(failingClient, "MorningDjTest", MAPPER, CLOCK);
        LocalDate date = LocalDate.of(2026, 12, 5);
        DynamoDbRepositoryException ex = assertThrows(DynamoDbRepositoryException.class, () -> repo.findByDate(date));

        assertEquals("getSlate", ex.operation());
        assertEquals("MorningDjTest", ex.tableName());
        assertEquals("SLATE#2026-12-05", ex.partitionKey());
        assertTrue(ex.getMessage().contains("SLATE#2026-12-05"));
    }

    private static DailySlate sampleSlate(LocalDate date, String primaryTitle, String videoId) {
        return DailySlate.of(
                date,
                TrackCandidate.of(
                        primaryTitle,
                        "Bon Iver",
                        "Album",
                        "indie-folk",
                        "Morning opener",
                        PreviewReference.of(
                                PreviewProvider.ITUNES,
                                "201",
                                "https://audio-ssl.itunes.apple.com/201.m4a",
                                "https://is1-ssl.mzstatic.com/art201.jpg"
                        ),
                        videoId
                ),
                TrackCandidate.of(
                        "Khudi",
                        "The Local Train",
                        "Vaaqif",
                        "hindi-indie-rock",
                        "Different vibe",
                        PreviewReference.of(PreviewProvider.DEEZER, "202", "https://cdns-preview-2.dzcdn.net/202.mp3"),
                        "yt-202"
                ),
                TrackCandidate.of(
                        "Midnight City",
                        "M83",
                        "Hurry Up",
                        "synth-pop",
                        "Comfort fallback",
                        PreviewReference.of(PreviewProvider.ITUNES, "203", "https://audio-ssl.itunes.apple.com/203.m4a"),
                        "yt-203"
                )
        );
    }

    private static final class InMemoryDynamoTableClient implements DynamoTableClient {
        private final Map<String, Map<String, AttributeValue>> items = new LinkedHashMap<>();
        private final int queryPageSize;

        InMemoryDynamoTableClient(int queryPageSize) {
            this.queryPageSize = queryPageSize;
        }

        @Override
        public GetItemResponse getItem(GetItemRequest request) {
            String key = compositeKey(request.key().get("PK").s(), request.key().get("SK").s());
            Map<String, AttributeValue> found = items.get(key);
            return found == null
                    ? GetItemResponse.builder().build()
                    : GetItemResponse.builder().item(found).build();
        }

        @Override
        public PutItemResponse putItem(PutItemRequest request) {
            String pk = request.item().get("PK").s();
            String sk = request.item().get("SK").s();
            String composite = compositeKey(pk, sk);
            Map<String, AttributeValue> existing = items.get(composite);

            String cond = request.conditionExpression();
            if ("attribute_not_exists(PK)".equals(cond) && existing != null) {
                throw ConditionalCheckFailedException.builder().message("Item already exists").build();
            }
            if (cond != null && cond.contains("slateDate <= :d") && existing != null) {
                String existingDate = existing.get("slateDate").s();
                String newDate = request.expressionAttributeValues().get(":d").s();
                if (existingDate.compareTo(newDate) > 0) {
                    throw ConditionalCheckFailedException.builder().message("Existing SLATE#LATEST is newer").build();
                }
            }

            items.put(composite, new LinkedHashMap<>(request.item()));
            return PutItemResponse.builder().build();
        }

        @Override
        public QueryResponse query(QueryRequest request) {
            String targetPk = request.expressionAttributeValues().get(":pk").s();
            List<Map<String, AttributeValue>> matching = new ArrayList<>();
            for (Map<String, AttributeValue> item : items.values()) {
                if (targetPk.equals(item.get("PK").s())) {
                    matching.add(item);
                }
            }

            int startIndex = 0;
            if (request.exclusiveStartKey() != null && !request.exclusiveStartKey().isEmpty()) {
                String startSk = request.exclusiveStartKey().get("SK").s();
                for (int i = 0; i < matching.size(); i++) {
                    if (startSk.equals(matching.get(i).get("SK").s())) {
                        startIndex = i + 1;
                        break;
                    }
                }
            }

            int endIndex = Math.min(matching.size(), startIndex + queryPageSize);
            List<Map<String, AttributeValue>> page = matching.subList(startIndex, endIndex);
            QueryResponse.Builder builder = QueryResponse.builder().items(page);
            if (endIndex < matching.size() && !page.isEmpty()) {
                Map<String, AttributeValue> last = page.get(page.size() - 1);
                builder.lastEvaluatedKey(Map.of("PK", last.get("PK"), "SK", last.get("SK")));
            }
            return builder.build();
        }

        @Override
        public UpdateItemResponse updateItem(UpdateItemRequest request) {
            String pk = request.key().get("PK").s();
            String sk = request.key().get("SK").s();
            String composite = compositeKey(pk, sk);

            Map<String, AttributeValue> row = items.computeIfAbsent(composite, ignored -> {
                Map<String, AttributeValue> created = new LinkedHashMap<>();
                created.put("PK", AttributeValue.fromS(pk));
                created.put("SK", AttributeValue.fromS(sk));
                return created;
            });

            Map<String, AttributeValue> vals = request.expressionAttributeValues();
            row.put("title", vals.get(":title"));
            row.put("artist", vals.get(":artist"));
            row.put("lastOutcome", vals.get(":outcome"));
            row.put("lastPlayedAtEpochMillis", vals.get(":ts"));
            if (vals.containsKey(":ytId")) {
                row.put("youtubeVideoId", vals.get(":ytId"));
            }
            return UpdateItemResponse.builder().build();
        }

        private static String compositeKey(String pk, String sk) {
            return pk + "|" + sk;
        }
    }
}
