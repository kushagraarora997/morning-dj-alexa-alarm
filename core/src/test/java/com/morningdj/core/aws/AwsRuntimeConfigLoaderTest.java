package com.morningdj.core.aws;

import com.morningdj.core.discovery.LastFmConfig;
import com.morningdj.core.notify.TelegramConfig;
import com.morningdj.core.youtube.YouTubeConfig;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AwsRuntimeConfigLoaderTest {

    @Test
    void prefersEnvironmentVariablesWithoutCallingSsm() {
        AtomicBoolean ssmCalled = new AtomicBoolean(false);
        ParameterStoreReader ssm = (name, decrypt) -> {
            ssmCalled.set(true);
            return Optional.empty();
        };

        AwsRuntimeConfigLoader loader = new AwsRuntimeConfigLoader(Map.of(
                TelegramConfig.ENV_BOT_TOKEN, "env-bot-tok",
                TelegramConfig.ENV_CHAT_ID, "env-chat",
                LastFmConfig.ENV_API_KEY, "env-lastfm",
                AwsRuntimeConfigLoader.ENV_TABLE_NAME, "MorningDjStaging"
        ), Optional.of(ssm));

        TelegramConfig tg = loader.loadTelegramConfig();
        assertEquals("env-bot-tok", tg.botToken());
        assertEquals("env-chat", tg.chatId());
        assertEquals("env-lastfm", loader.loadLastFmConfig().apiKey());
        assertEquals("MorningDjStaging", loader.loadTableName());
        assertFalse(ssmCalled.get());
    }

    @Test
    void fallsBackToSsmParameterStoreWithCustomPrefixAndDefaultsOptionalFields() {
        Map<String, String> fakeSsmParams = Map.of(
                "/custom-dj/youtube/client-id", "ssm-cid",
                "/custom-dj/youtube/client-secret", "ssm-csec",
                "/custom-dj/youtube/refresh-token", "ssm-rtok",
                "/custom-dj/telegram/bot-token", "ssm-bot",
                "/custom-dj/telegram/chat-id", "ssm-chat"
        );
        ParameterStoreReader ssm = (name, decrypt) -> Optional.ofNullable(fakeSsmParams.get(name));

        AwsRuntimeConfigLoader loader = new AwsRuntimeConfigLoader(
                Map.of(AwsRuntimeConfigLoader.ENV_SSM_PREFIX, "/custom-dj/"),
                Optional.of(ssm)
        );

        YouTubeConfig yt = loader.loadYouTubeConfig();
        assertEquals("ssm-cid", yt.clientId());
        assertEquals("ssm-csec", yt.clientSecret());
        assertEquals("ssm-rtok", yt.refreshToken());
        assertEquals(YouTubeConfig.DEFAULT_PLAYLIST_NAME, yt.targetPlaylistName());
        assertEquals(DynamoDbTrackRepository.DEFAULT_TABLE_NAME, loader.loadTableName());
        assertEquals("ssm-bot", loader.loadTelegramConfig().botToken());
    }

    @Test
    void throwsDescriptiveExceptionWhenRequiredConfigMissingFromBothEnvAndSsm() {
        AwsRuntimeConfigLoader loader = new AwsRuntimeConfigLoader(Map.of(), Optional.of((n, d) -> Optional.empty()));
        IllegalStateException ex = assertThrows(IllegalStateException.class, loader::loadLastFmConfig);
        assertTrue(ex.getMessage().contains(LastFmConfig.ENV_API_KEY));
        assertTrue(ex.getMessage().contains("/morning-dj/lastfm/api-key"));
    }
}
