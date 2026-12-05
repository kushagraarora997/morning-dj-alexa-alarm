package com.morningdj.core.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackTextNormalizerTest {

    @Test
    void stripsNoiseTagsAndSplitsYoutubeArtistTitlePairs() {
        assertArrayEquals(
                new String[]{"The Local Train", "Khudi"},
                TrackTextNormalizer.splitArtistAndTitle("The Local Train - Khudi [Official Audio] (4K)", "RandomChannel")
        );

        assertArrayEquals(
                new String[]{"Bon Iver", "Holocene"},
                TrackTextNormalizer.splitArtistAndTitle("Holocene (Lyrics)", "Bon Iver - Topic")
        );

        assertEquals("Midnight City", TrackTextNormalizer.stripVideoNoise("Midnight City (Official Music Video) [HD]"));
    }

    @Test
    void rejectsKaraokeCoversAndPrefersExactCatalogMatches() {
        int karaokeScore = TrackTextNormalizer.scoreMatch("M83", "Midnight City", "Studio Stars", "Midnight City (Karaoke Version)");
        int exactScore = TrackTextNormalizer.scoreMatch("M83", "Midnight City", "M83", "Midnight City");

        assertTrue(karaokeScore < 0);
        assertTrue(exactScore >= 100);
    }
}
