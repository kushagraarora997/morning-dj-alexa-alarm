package com.morningdj.core.util;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class LogDiagnosticsTest {

    @Test
    void sanitizesQueryApiKeysAndRedactsTelegramBotTokens() {
        URI lastFm = URI.create("https://ws.audioscrobbler.com/2.0/?method=track.getInfo&api_key=SECRET123&format=json");
        assertEquals("https://ws.audioscrobbler.com/2.0/", LogDiagnostics.sanitizeUri(lastFm));
        assertFalse(LogDiagnostics.sanitizeUri(lastFm).contains("SECRET123"));

        URI telegram = URI.create("https://api.telegram.org/bot987654:ABC_SECRET/sendMessage?parse_mode=HTML");
        assertEquals("https://api.telegram.org/bot***REDACTED***/sendMessage", LogDiagnostics.sanitizeUri(telegram));
        assertFalse(LogDiagnostics.sanitizeUri(telegram).contains("ABC_SECRET"));
    }

    @Test
    void truncatesMultilineLogsAndDescribesNullMessageExceptions() {
        assertEquals("line1 line2 line3", LogDiagnostics.truncate("  line1\nline2\t\rline3  ", 50));
        assertEquals("abc...", LogDiagnostics.truncate("abcdef", 3));
        assertEquals("IllegalStateException", LogDiagnostics.describeException(new IllegalStateException()));
        assertEquals("IllegalArgumentException: bad input",
                LogDiagnostics.describeException(new IllegalArgumentException("bad input")));
    }
}
