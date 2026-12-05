package com.morningdj.core.port;

import com.morningdj.core.domain.TrackCandidate;

import java.util.Optional;

/**
 * Official YouTube Data API v3 write boundary triggered when the user saves a playing track by voice.
 */
public interface YouTubeFeedbackWriter {

    /**
     * Resolves an official YouTube video ID for {@code track}, preferring pre-resolved/cached IDs first
     * before falling back to a single quota-managed {@code search.list}.
     */
    Optional<String> resolveVideoId(TrackCandidate track);

    /**
     * Rates the specified YouTube video as {@code like} ({@code videos.rate}).
     */
    void likeVideo(String videoId);

    /**
     * Adds {@code videoId} to the target playlist name (creating or reusing {@code playlistName}).
     */
    void addToPlaylist(String videoId, String playlistName);
}
