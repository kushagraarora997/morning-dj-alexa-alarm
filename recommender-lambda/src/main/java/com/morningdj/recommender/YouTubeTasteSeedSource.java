package com.morningdj.recommender;

import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.util.LogDiagnostics;
import com.morningdj.core.youtube.YouTubeLibraryReader;
import com.morningdj.core.youtube.YouTubeLibraryReader.ParsedTrack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Adapts {@link YouTubeLibraryReader} and {@link PreviewResolver} into {@link TasteSeedSource},
 * hydrating YouTube taste tracks with verified HTTPS 30-second preview references while bounding
 * outbound preview lookups per nightly run.
 */
public final class YouTubeTasteSeedSource implements TasteSeedSource {

    public static final int DEFAULT_MAX_LIKED_ITEMS = 25;
    public static final int DEFAULT_MAX_PLAYLISTS = 4;
    public static final int DEFAULT_MAX_PER_PLAYLIST = 15;
    public static final int DEFAULT_MAX_HYDRATED_SEEDS = 15;

    private static final System.Logger LOGGER = System.getLogger(YouTubeTasteSeedSource.class.getName());

    private final YouTubeLibraryReader libraryReader;
    private final PreviewResolver previewResolver;
    private final int maxLikedItems;
    private final int maxPlaylists;
    private final int maxPerPlaylist;
    private final int maxHydratedSeeds;

    /**
     * Creates a seed source with balanced nightly defaults.
     */
    public YouTubeTasteSeedSource(YouTubeLibraryReader libraryReader, PreviewResolver previewResolver) {
        this(
                libraryReader,
                previewResolver,
                DEFAULT_MAX_LIKED_ITEMS,
                DEFAULT_MAX_PLAYLISTS,
                DEFAULT_MAX_PER_PLAYLIST,
                DEFAULT_MAX_HYDRATED_SEEDS
        );
    }

    /**
     * Creates a seed source with explicit library read and preview hydration limits.
     */
    public YouTubeTasteSeedSource(
            YouTubeLibraryReader libraryReader,
            PreviewResolver previewResolver,
            int maxLikedItems,
            int maxPlaylists,
            int maxPerPlaylist,
            int maxHydratedSeeds
    ) {
        this.libraryReader = Objects.requireNonNull(libraryReader, "libraryReader must not be null");
        this.previewResolver = Objects.requireNonNull(previewResolver, "previewResolver must not be null");
        this.maxLikedItems = Math.max(0, maxLikedItems);
        this.maxPlaylists = Math.max(0, maxPlaylists);
        this.maxPerPlaylist = Math.max(0, maxPerPlaylist);
        this.maxHydratedSeeds = Math.max(1, maxHydratedSeeds);
    }

    @Override
    public List<TrackCandidate> loadSeedTracks() throws IOException {
        List<ParsedTrack> parsedTracks = libraryReader.readTasteSeedTracks(
                maxLikedItems,
                maxPlaylists,
                maxPerPlaylist
        );
        List<TrackCandidate> hydrated = new ArrayList<>();
        for (ParsedTrack parsed : parsedTracks) {
            if (hydrated.size() >= maxHydratedSeeds) {
                break;
            }
            if (parsed.artist() == null || parsed.artist().isBlank()
                    || parsed.title() == null || parsed.title().isBlank()) {
                continue;
            }
            Optional<PreviewReference> preview = previewResolver.resolvePreview(parsed.artist(), parsed.title());
            if (preview.isEmpty()) {
                LOGGER.log(System.Logger.Level.DEBUG,
                        "[MDJ-SEED-SKIP] No official preview found for key={0}",
                        parsed.normalizedKey());
                continue;
            }
            String playlistSource = parsed.sourcePlaylistTitle() == null || parsed.sourcePlaylistTitle().isBlank()
                    ? "YouTube Music"
                    : parsed.sourcePlaylistTitle().trim();
            hydrated.add(TrackCandidate.of(
                    parsed.title(),
                    parsed.artist(),
                    "",
                    "familiar-favorite",
                    "Picked from your " + playlistSource + " favorites",
                    preview.get(),
                    parsed.videoId()
            ));
        }

        LOGGER.log(System.Logger.Level.INFO,
                "[MDJ-SEED-READY] rawParsed={0} hydratedPlayable={1}",
                parsedTracks.size(), hydrated.size());
        if (parsedTracks.isEmpty()) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "[MDJ-SEED-EMPTY] YouTube library reader returned zero category=10 tracks ({0})",
                    LogDiagnostics.truncate("maxLiked=" + maxLikedItems + ",maxPlaylists=" + maxPlaylists, 80));
        }
        return List.copyOf(hydrated);
    }
}
