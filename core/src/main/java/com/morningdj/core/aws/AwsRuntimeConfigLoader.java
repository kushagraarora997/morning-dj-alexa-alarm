package com.morningdj.core.aws;

import com.morningdj.core.discovery.LastFmConfig;
import com.morningdj.core.notify.TelegramConfig;
import com.morningdj.core.youtube.YouTubeConfig;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves Morning DJ secrets and configuration with **Environment Variable -> AWS SSM Parameter Store**
 * precedence so local runs can use env vars without SSM while AWS Lambdas load SecureStrings on demand.
 */
public final class AwsRuntimeConfigLoader {

    public static final String ENV_SSM_PREFIX = "MORNING_DJ_SSM_PREFIX";
    public static final String ENV_TABLE_NAME = "MORNING_DJ_TABLE_NAME";
    public static final String DEFAULT_SSM_PREFIX = "/morning-dj";

    private final Map<String, String> env;
    private final Optional<ParameterStoreReader> parameterReader;
    private final String ssmPrefix;

    /**
     * Creates a loader backed by process environment variables and an explicit {@link ParameterStoreReader}.
     */
    public AwsRuntimeConfigLoader(Map<String, String> env, Optional<ParameterStoreReader> parameterReader) {
        this.env = Objects.requireNonNull(env, "env must not be null");
        this.parameterReader = Objects.requireNonNull(parameterReader, "parameterReader must not be null");
        String configuredPrefix = env.getOrDefault(ENV_SSM_PREFIX, DEFAULT_SSM_PREFIX);
        String trimmed = configuredPrefix == null ? DEFAULT_SSM_PREFIX : configuredPrefix.trim();
        this.ssmPrefix = trimmed.isEmpty() ? DEFAULT_SSM_PREFIX : trimmed.replaceAll("/+$", "");
    }

    /**
     * Loads the DynamoDB single-table name (env {@code MORNING_DJ_TABLE_NAME}, SSM {@code dynamodb/table-name},
     * or default {@link DynamoDbTrackRepository#DEFAULT_TABLE_NAME}).
     */
    public String loadTableName() {
        return resolveOptional(ENV_TABLE_NAME, "dynamodb/table-name", false)
                .orElse(DynamoDbTrackRepository.DEFAULT_TABLE_NAME);
    }

    /**
     * Loads Telegram credentials from env or SSM ({@code telegram/bot-token}, {@code telegram/chat-id}).
     */
    public TelegramConfig loadTelegramConfig() {
        String token = resolveRequired(TelegramConfig.ENV_BOT_TOKEN, "telegram/bot-token", true);
        String chatId = resolveRequired(TelegramConfig.ENV_CHAT_ID, "telegram/chat-id", false);
        return TelegramConfig.of(token, chatId);
    }

    /**
     * Loads Last.fm credentials from env or SSM ({@code lastfm/api-key}).
     */
    public LastFmConfig loadLastFmConfig() {
        return LastFmConfig.of(resolveRequired(LastFmConfig.ENV_API_KEY, "lastfm/api-key", true));
    }

    /**
     * Loads YouTube OAuth credentials and playlist target from env or SSM.
     */
    public YouTubeConfig loadYouTubeConfig() {
        String clientId = resolveRequired(YouTubeConfig.ENV_CLIENT_ID, "youtube/client-id", true);
        String clientSecret = resolveRequired(YouTubeConfig.ENV_CLIENT_SECRET, "youtube/client-secret", true);
        String refreshToken = resolveRequired(YouTubeConfig.ENV_REFRESH_TOKEN, "youtube/refresh-token", true);
        String playlistName = resolveOptional(YouTubeConfig.ENV_PLAYLIST_NAME, "youtube/playlist-name", false)
                .orElse(YouTubeConfig.DEFAULT_PLAYLIST_NAME);
        return new YouTubeConfig(
                clientId,
                clientSecret,
                refreshToken,
                playlistName,
                YouTubeConfig.DEFAULT_API_BASE_URI,
                YouTubeConfig.DEFAULT_TOKEN_URI
        );
    }

    private String resolveRequired(String envKey, String ssmRelativePath, boolean decrypt) {
        return resolveOptional(envKey, ssmRelativePath, decrypt)
                .orElseThrow(() -> new IllegalStateException(
                        "Missing configuration '" + envKey + "' (and SSM '" + ssmPrefix + "/" + ssmRelativePath + "')"
                ));
    }

    private Optional<String> resolveOptional(String envKey, String ssmRelativePath, boolean decrypt) {
        String envVal = env.get(envKey);
        if (envVal != null && !envVal.isBlank()) {
            return Optional.of(envVal.trim());
        }
        String fullPath = ssmPrefix + "/" + ssmRelativePath;
        return parameterReader.flatMap(reader -> reader.getParameter(fullPath, decrypt));
    }
}
