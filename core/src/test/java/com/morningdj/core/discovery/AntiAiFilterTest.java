package com.morningdj.core.discovery;

import com.morningdj.core.domain.PreviewProvider;
import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.port.MusicDiscoveryProvider.DiscoveryCandidate;
import com.morningdj.core.port.PreviewResolver;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AntiAiFilterTest {

    private static final PreviewResolver VALID_PREVIEW_RESOLVER = new PreviewResolver() {
        @Override
        public Optional<PreviewReference> resolvePreview(String artist, String title) {
            return Optional.of(PreviewReference.of(PreviewProvider.ITUNES, "500", "https://audio-ssl.itunes.apple.com/500.m4a"));
        }

        @Override
        public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
            return Optional.of(existing);
        }
    };

    private static final PreviewResolver EMPTY_PREVIEW_RESOLVER = new PreviewResolver() {
        @Override
        public Optional<PreviewReference> resolvePreview(String artist, String title) {
            return Optional.empty();
        }

        @Override
        public Optional<PreviewReference> refreshPreview(PreviewReference existing) {
            return Optional.empty();
        }
    };

    @Test
    void rejectsCandidateMissingBothItunesAndDeezerPreviews() {
        AntiAiFilter filter = new AntiAiFilter(EMPTY_PREVIEW_RESOLVER, (a, t) -> true);
        DiscoveryCandidate cand = new DiscoveryCandidate("Choo Lo", "The Local Train", "Aalas Ka Pedh", "indie", "Similar", 50_000, "lastfm");

        assertTrue(filter.verifyAndBuild(cand).isEmpty());
    }

    @Test
    void rejectsBelowThresholdListenersAndAiSlopKeywordsWithoutFalsePositivesOnStudio() {
        AntiAiFilter filter = new AntiAiFilter(VALID_PREVIEW_RESOLVER, (a, t) -> true);

        assertTrue(filter.verifyAndBuild(
                new DiscoveryCandidate("New Song", "Nobody", "", "pop", "reason", 0, "lastfm")
        ).isEmpty());
        assertTrue(filter.verifyAndBuild(
                new DiscoveryCandidate("Underground Track", "Indie Act", "", "pop", "reason", 250, "lastfm")
        ).isEmpty());

        assertTrue(filter.verifyAndBuild(
                new DiscoveryCandidate("Chill Beats (AI Generated)", "Bot", "", "lofi", "reason", 50_000, "lastfm")
        ).isEmpty());
        assertTrue(filter.verifyAndBuild(
                new DiscoveryCandidate("Suno Morning Mix", "Suno AI", "", "lofi", "reason", 50_000, "lastfm")
        ).isEmpty());
        assertTrue(filter.verifyAndBuild(
                new DiscoveryCandidate("Wake Up", "Udio Collective", "", "pop", "reason", 50_000, "lastfm")
        ).isEmpty());

        // Word-boundary check: "Studio" contains "udio" as substring, must NOT trigger false rejection
        DiscoveryCandidate liveInStudio = new DiscoveryCandidate(
                "Holocene (Live in Studio)",
                "Bon Iver",
                "Studio Sessions",
                "indie-folk",
                "Similar acoustic vibe",
                95_000,
                "lastfm"
        );
        assertFalse(AntiAiFilter.containsAiSlopSignal(liveInStudio));
        assertTrue(filter.verifyAndBuild(liveInStudio).isPresent());
    }

    @Test
    void acceptsLegitimateHumanTrackOnlyWhenReleaseVerificationAndPreviewPass() {
        AntiAiFilter rejectingMbFilter = new AntiAiFilter(VALID_PREVIEW_RESOLVER, (a, t) -> false);
        DiscoveryCandidate legitimate = new DiscoveryCandidate(
                "Midnight City",
                "M83",
                "Hurry Up, We're Dreaming",
                "synth-pop",
                "High-energy wake-up pick",
                900_000,
                "lastfm"
        );
        assertTrue(rejectingMbFilter.verifyAndBuild(legitimate).isEmpty());

        AntiAiFilter strictFilter = new AntiAiFilter(VALID_PREVIEW_RESOLVER, (a, t) -> true);
        TrackCandidate verified = strictFilter.verifyAndBuild(legitimate).orElseThrow();
        assertEquals("Midnight City", verified.title());
        assertEquals("M83", verified.artist());
        assertEquals(PreviewProvider.ITUNES, verified.preview().provider());
    }
}
