package com.morningdj.core.notify;

import java.net.URI;
import java.util.Map;
import java.util.Objects;

/**
 * Runtime configuration for Telegram Bot API delivery loaded from environment variables or SSM.
 */
public record TelegramConfig(
        String botToken,
        String chatId,
        URI baseUri
) {
    /**
     * Official Telegram Bot API base URI.
     */
    public static final URI DEFAULT_BASE_URI = URI.create("https://api.telegram.org");

    /**
     * Environment variable holding the BotFather token.
     */
    public static final String ENV_BOT_TOKEN = "TELEGRAM_BOT_TOKEN";

    /**
     * Environment variable holding the destination user chat ID.
     */
    public static final String ENV_CHAT_ID = "TELEGRAM_CHAT_ID";

    /**
     * Validates non-blank credentials and base URI.
     */
    public TelegramConfig {
        if (botToken == null || botToken.isBlank()) {
            throw new IllegalArgumentException("botToken must not be blank");
        }
        if (chatId == null || chatId.isBlank()) {
            throw new IllegalArgumentException("chatId must not be blank");
        }
        botToken = botToken.trim();
        chatId = chatId.trim();
        baseUri = baseUri == null ? DEFAULT_BASE_URI : baseUri;
        if (baseUri.getScheme() == null || baseUri.getHost() == null || baseUri.getHost().isBlank()) {
            throw new IllegalArgumentException("baseUri must have valid scheme and host");
        }
    }

    /**
     * Builds config targeting {@link #DEFAULT_BASE_URI}.
     */
    public static TelegramConfig of(String botToken, String chatId) {
        return new TelegramConfig(botToken, chatId, DEFAULT_BASE_URI);
    }

    /**
     * Loads config from process environment variables ({@link #ENV_BOT_TOKEN}, {@link #ENV_CHAT_ID}).
     */
    public static TelegramConfig fromEnvironment() {
        return fromMap(System.getenv());
    }

    /**
     * Loads config from a key-value map (testable alternative to {@link System#getenv()}).
     */
    public static TelegramConfig fromMap(Map<String, String> env) {
        Objects.requireNonNull(env, "env must not be null");
        return of(env.get(ENV_BOT_TOKEN), env.get(ENV_CHAT_ID));
    }

    /**
     * Builds the {@code sendMessage} endpoint URI without exposing the secret token in exception messages.
     */
    public URI sendMessageUri() {
        String normalizedBase = baseUri.toString().replaceAll("/+$", "");
        return URI.create(normalizedBase + "/bot" + botToken + "/sendMessage");
    }
}
