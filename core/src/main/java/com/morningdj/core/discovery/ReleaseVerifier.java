package com.morningdj.core.discovery;

/**
 * Port verifying that an artist and recording exist in an independent human release catalog
 * (e.g., MusicBrainz) before entering Morning DJ recommendations.
 */
@FunctionalInterface
public interface ReleaseVerifier {

    /**
     * Returns {@code true} when {@code artist} and {@code title} correspond to an authentic catalog release.
     */
    boolean hasVerifiedRelease(String artist, String title);
}
