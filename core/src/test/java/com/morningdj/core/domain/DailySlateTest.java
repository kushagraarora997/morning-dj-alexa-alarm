package com.morningdj.core.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DailySlateTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 5);

    @Test
    void enforcesDifferentGenreClusterBetweenPrimaryAndBackup2() {
        TrackCandidate primary = track("Midnight City", "M83", "synth-pop", "101");
        TrackCandidate sameGenreBackup = track("Instant Crush", "Daft Punk", "Synth-Pop", "102");
        TrackCandidate backup3 = track("Holocene", "Bon Iver", "indie-folk", "103");

        assertThrows(IllegalArgumentException.class,
                () -> DailySlate.of(DATE, primary, sameGenreBackup, backup3));
    }

    @Test
    void rejectsNonHttpsPreviewUrl() {
        assertThrows(IllegalArgumentException.class,
                () -> PreviewReference.of(PreviewProvider.ITUNES, "101", "http://audio-ssl.itunes.apple.com/preview.m4a"));
    }

    @Test
    void preservesSavedFeedbackWhenLaterMarkedSkipped() {
        TrackCandidate primary = track("Midnight City", "M83", "synth-pop", "101");
        TrackCandidate backup2 = track("Khudi", "The Local Train", "hindi-indie-rock", "102");
        TrackCandidate backup3 = track("Holocene", "Bon Iver", "indie-folk", "103");

        DailySlate slate = DailySlate.of(DATE, primary, backup2, backup3)
                .markActiveSaved()
                .skipActiveAndSwitchTo(TrackSlot.BACKUP_2);

        assertEquals(FeedbackAction.SAVED, slate.slotState(TrackSlot.PRIMARY).feedback());
        assertEquals(TrackSlot.BACKUP_2, slate.activeSlot());
    }

    @Test
    void slotMapIsUnmodifiable() {
        DailySlate slate = DailySlate.of(
                DATE,
                track("Midnight City", "M83", "synth-pop", "101"),
                track("Khudi", "The Local Train", "hindi-indie-rock", "102"),
                track("Holocene", "Bon Iver", "indie-folk", "103")
        );

        assertThrows(UnsupportedOperationException.class,
                () -> slate.slots().put(TrackSlot.PRIMARY, SlotState.initial(slate.activeTrack())));
    }

    @Test
    void normalizesCanonicalTrackKeysConsistentlyAcrossNoiseTags() {
        assertEquals(
                TrackCandidate.normalizeKey("The Local Train", "Khudi"),
                TrackCandidate.normalizeKey("The Local Train", "Khudi (Official Video) [HD]")
        );
        assertEquals("the local train::khudi", TrackCandidate.normalizeKey("The Local Train", "Khudi (Lyrics)"));
    }

    private static TrackCandidate track(String title, String artist, String genre, String id) {
        return TrackCandidate.of(
                title,
                artist,
                "Test Album",
                genre,
                "Matches your recent favorites",
                PreviewReference.of(PreviewProvider.ITUNES, id, "https://audio-ssl.itunes.apple.com/" + id + ".m4a"),
                "yt-" + id
        );
    }
}
