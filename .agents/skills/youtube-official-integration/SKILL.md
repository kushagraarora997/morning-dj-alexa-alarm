---
name: youtube-official-integration
description: >-
  Guides implementation and debugging of official YouTube Data API v3 reads
  (liked songs and playlists) and writes (liking and adding to a discography
  playlist) plus anti-AI track verification. Use when building or updating the
  YouTube ingestion or feedback-saving logic.
---

# Official YouTube Music & Anti-AI Verification

Follow this workflow to stay 100% compliant with official APIs and zero ban risk.

## Steps

1. **Verify Official-Only Constraint:** Never use `yt-dlp`, Seal, browser cookies, or unofficial YouTube Music clients.
2. **Read Taste Signals Safely:**
   - Call `channels.list(part=contentDetails, mine=true)` to obtain the `LL` Likes playlist ID.
   - Fetch `playlistItems.list` for `LL` and user music playlists.
   - Filter out non-music `LL` items by checking `videos.list(part=snippet,contentDetails)` for `categoryId == "10"`.
3. **Verify Non-AI Track & Playable Preview:**
   - Cross-check candidate tracks with Last.fm (`track.getInfo`), MusicBrainz, and iTunes Search API (or Deezer API fallback).
   - Reject any candidate lacking a valid HTTPS `previewUrl` or legitimate human release/listener signals.
4. **Write Voice Feedback ("Save This Song"):**
   - Use cached `youtubeVideoId` from DynamoDB if available (avoiding unnecessary 100-unit `search.list` calls).
   - Call `videos.rate(id=videoId, rating="like")` (50 quota units).
   - Call `playlistItems.insert` into the `"Alexa Morning Discography"` playlist (50 quota units).

## Validation

- Verify `YouTubeLibraryReaderTest`, `AntiAiFilterTest`, and `PreviewResolverTest` pass with mocked API responses.
- Verify daily quota usage remains well below 10,000 units/day.

