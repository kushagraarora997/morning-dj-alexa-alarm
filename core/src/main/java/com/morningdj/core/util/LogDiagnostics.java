package com.morningdj.core.util;

import java.net.URI;
import java.util.regex.Pattern;

/**
 * Shared CloudWatch-friendly log sanitization and formatting helpers ensuring errors include
 * rich context ({@code [MDJ-*]} diagnostic codes, HTTP path/status, and single-line messages)
 * while stripping query strings and Telegram bot tokens so credentials never leak into logs.
 */
public final class LogDiagnostics {

    private static final int DEFAULT_MAX_LEN = 240;
    private static final Pattern BOT_TOKEN_PATH = Pattern.compile("/bot[^/]+/");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private LogDiagnostics() {
    }

    /**
     * Strips query parameters (which may contain API keys like {@code api_key=...}) and redacts
     * Telegram {@code /bot<token>/} segments from logged endpoints.
     */
    public static String sanitizeUri(URI uri) {
        if (uri == null) {
            return "<null-uri>";
        }
        String scheme = uri.getScheme() == null ? "https" : uri.getScheme();
        String authority = uri.getRawAuthority() == null ? "" : uri.getRawAuthority();
        String path = uri.getRawPath() == null ? "" : BOT_TOKEN_PATH.matcher(uri.getRawPath()).replaceFirst("/bot***REDACTED***/");
        return scheme + "://" + authority + path;
    }

    /**
     * Normalizes newlines into spaces and caps length at 240 chars for single-line CloudWatch Logs entries.
     */
    public static String truncate(String raw) {
        return truncate(raw, DEFAULT_MAX_LEN);
    }

    /**
     * Normalizes newlines into spaces and truncates to {@code maxLen}.
     */
    public static String truncate(String raw, int maxLen) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String singleLine = WHITESPACE.matcher(raw.trim()).replaceAll(" ");
        return singleLine.length() <= maxLen ? singleLine : singleLine.substring(0, maxLen) + "...";
    }

    /**
     * Formats an exception into {@code SimpleClassName: message} safely even when {@code getMessage()} is null.
     */
    public static String describeException(Throwable ex) {
        if (ex == null) {
            return "<no-exception>";
        }
        String type = ex.getClass().getSimpleName();
        String msg = ex.getMessage();
        return (msg == null || msg.isBlank()) ? type : type + ": " + truncate(msg);
    }
}
