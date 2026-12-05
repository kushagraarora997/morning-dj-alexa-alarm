package com.morningdj.core.aws;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.DailySlate;
import com.morningdj.core.domain.FeedbackAction;
import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.SlotState;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.domain.TrackSlot;
import com.morningdj.core.util.LogDiagnostics;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Maps {@link DailySlate} records to and from single-table DynamoDB item attribute maps.
 */
final class DynamoDbSlateCodec {

    private static final System.Logger LOGGER = System.getLogger(DynamoDbSlateCodec.class.getName());
    private static final TypeReference<Map<String, StoredSlot>> SLOTS_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    DynamoDbSlateCodec(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    Map<String, AttributeValue> toItem(String pk, DailySlate slate, Instant updatedAt) {
        Map<String, StoredSlot> serializedSlots = new LinkedHashMap<>();
        for (TrackSlot slot : TrackSlot.values()) {
            serializedSlots.put(slot.name(), StoredSlot.fromDomain(slate.slotState(slot)));
        }

        String slotsJson;
        try {
            slotsJson = objectMapper.writeValueAsString(serializedSlots);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new UncheckedIOException("Failed serializing DailySlate slots for " + slate.date(), ex);
        }

        Map<String, AttributeValue> item = new LinkedHashMap<>();
        item.put("PK", AttributeValue.fromS(pk));
        item.put("SK", AttributeValue.fromS(DynamoDbTrackRepository.SK_METADATA));
        item.put("itemType", AttributeValue.fromS("SLATE"));
        item.put("slateDate", AttributeValue.fromS(slate.date().toString()));
        item.put("activeSlot", AttributeValue.fromS(slate.activeSlot().name()));
        item.put("slotsJson", AttributeValue.fromS(slotsJson));
        item.put("updatedAtEpochMillis", AttributeValue.fromN(Long.toString(updatedAt.toEpochMilli())));
        return item;
    }

    Optional<DailySlate> fromItem(Map<String, AttributeValue> item) {
        if (item == null || item.isEmpty()) {
            return Optional.empty();
        }
        try {
            String rawDate = stringAttr(item, "slateDate");
            String rawActiveSlot = stringAttr(item, "activeSlot");
            String slotsJson = stringAttr(item, "slotsJson");
            if (rawDate.isBlank() || rawActiveSlot.isBlank() || slotsJson.isBlank()) {
                return Optional.empty();
            }

            LocalDate date = LocalDate.parse(rawDate);
            TrackSlot activeSlot = TrackSlot.parse(rawActiveSlot)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown activeSlot: " + rawActiveSlot));

            Map<String, StoredSlot> parsedSlots = objectMapper.readValue(slotsJson, SLOTS_TYPE);
            EnumMap<TrackSlot, SlotState> slots = new EnumMap<>(TrackSlot.class);
            for (TrackSlot slot : TrackSlot.values()) {
                StoredSlot stored = parsedSlots.get(slot.name());
                if (stored == null) {
                    throw new IllegalArgumentException("Missing serialized slot: " + slot);
                }
                slots.put(slot, stored.toDomain());
            }
            return Optional.of(new DailySlate(date, activeSlot, slots));
        } catch (Exception ex) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-DDB-CODEC] Ignoring malformed DailySlate item pk={0} date={1} err={2}",
                    stringAttr(item, "PK"), stringAttr(item, "slateDate"), LogDiagnostics.describeException(ex));
            return Optional.empty();
        }
    }

    private static String stringAttr(Map<String, AttributeValue> item, String name) {
        AttributeValue value = item.get(name);
        return value != null && value.s() != null ? value.s() : "";
    }

    private record StoredSlot(
            String trackKey,
            String title,
            String artist,
            String album,
            String genreCluster,
            String reasonSummary,
            String previewProvider,
            String previewTrackId,
            String previewUrl,
            String artworkUrl,
            String youtubeVideoId,
            String feedback
    ) {
        static StoredSlot fromDomain(SlotState state) {
            TrackCandidate track = state.track();
            PreviewReference preview = track.preview();
            return new StoredSlot(
                    track.trackKey(),
                    track.title(),
                    track.artist(),
                    track.album(),
                    track.genreCluster(),
                    track.reasonSummary(),
                    preview.provider().name(),
                    preview.trackId(),
                    preview.previewUrl().toString(),
                    preview.artworkUrl().map(Object::toString).orElse(null),
                    track.youtubeVideoId().orElse(null),
                    state.feedback().name()
            );
        }

        SlotState toDomain() {
            PreviewReference preview = PreviewReference.of(
                    PreviewProvider.valueOf(previewProvider),
                    previewTrackId,
                    previewUrl,
                    artworkUrl
            );
            TrackCandidate candidate = new TrackCandidate(
                    trackKey,
                    title,
                    artist,
                    album,
                    genreCluster,
                    reasonSummary,
                    preview,
                    Optional.ofNullable(youtubeVideoId)
            );
            return new SlotState(candidate, FeedbackAction.valueOf(feedback));
        }
    }
}
