package com.morningdj.core.notify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.http.HttpRequestData;
import com.morningdj.core.http.HttpResponseData;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.util.TextEscapers;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link NotificationSender} implementation backed by the free Telegram Bot API ({@code sendMessage}).
 * Uses strict HTML escaping ({@link TextEscapers#escapeHtml(String)}) for {@code parse_mode=HTML}
 * and degrades gracefully on HTTP/IO errors without failing Alexa voice confirmations.
 */
public final class TelegramNotificationSender implements NotificationSender {

    private static final System.Logger LOGGER = System.getLogger(TelegramNotificationSender.class.getName());
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(4);

    private final TelegramConfig config;
    private final ResilientHttpClient httpClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates a sender with a default Jackson {@link ObjectMapper}.
     */
    public TelegramNotificationSender(TelegramConfig config, ResilientHttpClient httpClient) {
        this(config, httpClient, new ObjectMapper());
    }

    /**
     * Creates a sender with explicit config, HTTP client, and JSON mapper.
     */
    public TelegramNotificationSender(
            TelegramConfig config,
            ResilientHttpClient httpClient,
            ObjectMapper objectMapper
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public NotificationResult sendSavedSong(
            TrackCandidate savedTrack,
            String playlistName,
            Optional<String> resolvedVideoId
    ) {
        Objects.requireNonNull(savedTrack, "savedTrack must not be null");
        if (playlistName == null || playlistName.isBlank()) {
            throw new IllegalArgumentException("playlistName must not be blank");
        }

        Optional<String> videoId = (resolvedVideoId != null && resolvedVideoId.isPresent())
                ? resolvedVideoId.filter(id -> !id.isBlank())
                : savedTrack.youtubeVideoId();

        String youtubeUrl = buildYouTubeMusicUrl(savedTrack, videoId);
        String reason = savedTrack.reasonSummary().isBlank()
                ? "Selected from your Morning DJ taste profile"
                : savedTrack.reasonSummary();

        String html = """
                \uD83C\uDFB5 <b>Morning DJ \u2014 Saved to Your Discography!</b>

                <b>Track:</b> %s
                <b>Artist:</b> %s
                <b>Vibe / Genre:</b> %s
                <b>Picked Because:</b> %s

                \u2705 Liked on YouTube Music
                \u2705 Added to <i>%s</i>

                \u25B6\uFE0F <a href="%s">Listen Full Song on YouTube Music</a>"""
                .formatted(
                        TextEscapers.escapeHtml(savedTrack.title()),
                        TextEscapers.escapeHtml(savedTrack.artist()),
                        TextEscapers.escapeHtml(savedTrack.genreCluster()),
                        TextEscapers.escapeHtml(reason),
                        TextEscapers.escapeHtml(playlistName.trim()),
                        TextEscapers.escapeHtml(youtubeUrl)
                );

        return postHtmlMessage(html);
    }

    @Override
    public NotificationResult sendOperationalAlert(String alertTitle, String details) {
        String safeTitle = (alertTitle == null || alertTitle.isBlank()) ? "Morning DJ Alert" : alertTitle.trim();
        String safeDetails = details == null ? "" : details.trim();
        String html = """
                \u26A0\uFE0F <b>Morning DJ \u2014 %s</b>

                %s"""
                .formatted(
                        TextEscapers.escapeHtml(safeTitle),
                        TextEscapers.escapeHtml(safeDetails)
                );
        return postHtmlMessage(html);
    }

    private NotificationResult postHtmlMessage(String htmlText) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", config.chatId());
            payload.put("text", htmlText);
            payload.put("parse_mode", "HTML");

            String jsonBody = objectMapper.writeValueAsString(payload);
            HttpResponseData response = httpClient.execute(
                    HttpRequestData.postJson(config.sendMessageUri(), jsonBody, REQUEST_TIMEOUT)
            );
            if (response.is2xx()) {
                return NotificationResult.ok(response.statusCode());
            }
            LOGGER.log(System.Logger.Level.WARNING,
                    "Telegram sendMessage returned non-2xx status={0} body={1}",
                    response.statusCode(),
                    truncateForLog(response.body()));
            return NotificationResult.failure(response.statusCode(), "Telegram API returned HTTP " + response.statusCode());
        } catch (Exception ex) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Telegram sendMessage failed gracefully without blocking caller: {0}",
                    ex.getMessage());
            return NotificationResult.failure(0, ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }

    private static String buildYouTubeMusicUrl(TrackCandidate track, Optional<String> videoId) {
        if (videoId.isPresent()) {
            String encodedId = URLEncoder.encode(videoId.get().trim(), StandardCharsets.UTF_8);
            return "https://music.youtube.com/watch?v=" + encodedId;
        }
        String query = URLEncoder.encode(track.artist() + " " + track.title(), StandardCharsets.UTF_8);
        return "https://music.youtube.com/search?q=" + query;
    }

    private static String truncateForLog(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return raw.length() <= 200 ? raw : raw.substring(0, 200) + "...";
    }
}
