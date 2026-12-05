package com.morningdj.core.util;

/**
 * Shared single-pass XML/HTML character escapers for Alexa SSML speech responses
 * and Telegram Bot API {@code parse_mode=HTML} messages.
 */
public final class TextEscapers {
    private TextEscapers() {
    }

    /**
     * Escapes special XML characters in untrusted song/artist metadata for safe embedding inside Alexa {@code <speak>} SSML.
     */
    public static String escapeSsml(String text) {
        return escapeMarkup(text, "&apos;");
    }

    /**
     * Escapes special HTML characters in untrusted song/artist metadata for Telegram {@code parse_mode="HTML"}.
     */
    public static String escapeHtml(String text) {
        return escapeMarkup(text, "&#39;");
    }

    private static String escapeMarkup(String text, String apostropheEntity) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append(apostropheEntity);
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
