package com.morningdj.core.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextEscapersTest {

    @Test
    void escapesSpecialCharactersForSsmlAndHtml() {
        String raw = "Rock & Roll <Live> \"Deluxe\" '99";

        assertEquals("Rock &amp; Roll &lt;Live&gt; &quot;Deluxe&quot; &apos;99", TextEscapers.escapeSsml(raw));
        assertEquals("Rock &amp; Roll &lt;Live&gt; &quot;Deluxe&quot; &#39;99", TextEscapers.escapeHtml(raw));
    }

    @Test
    void returnsEmptyStringForNullOrEmptyInputs() {
        assertEquals("", TextEscapers.escapeSsml(null));
        assertEquals("", TextEscapers.escapeSsml(""));
        assertEquals("", TextEscapers.escapeHtml(null));
        assertEquals("", TextEscapers.escapeHtml(""));
    }
}
