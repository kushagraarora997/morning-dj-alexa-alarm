# Knowledge Base — Morning DJ

Verified technical reference for APIs, constraints, architecture, and templates used in this project.

---

## 1. YouTube Data API v3 (Official)

- **Auth:** OAuth 2.0 (Google Cloud Project in **Testing** mode — add only your own Google account as a Test User). Note: Google apps in "Testing" mode may expire refresh tokens every 7 days unless published to "In Production" (still private/unverified for personal use up to 100 users—keep this in mind when setting up OAuth!).
- **Quota:** 10,000 units/day free.
- **Why YouTube Alone Cannot Power Alexa Playback or Similarity Discovery:**
  - **No Audio Stream URLs:** YouTube Data API v3 returns metadata only—never raw `.mp3`/`.m4a` stream URLs (and YouTube ToS prohibits extracting/streaming raw audio outside official embedded players). Alexa `AudioPlayer` only accepts direct HTTPS audio streams, and Amazon Echo has **no official YouTube Music skill**. That is why **iTunes / Deezer** provide the legal 30-second HTTPS audio preview on Echo while **YouTube Music** remains the taste source and save destination.
  - **No Similarity / Feed APIs:** Google deprecated & removed `search.list(relatedToVideoId=...)` and does not expose personal YT Music "Home/Discover" feeds or Watch History (`HL`). Using `search.list` for discovery would also burn 100 units/call and mix non-music/AI uploads, whereas Last.fm / ListenBrainz / MusicBrainz give clean music similarity + human listener verification at 0 YouTube quota cost.
- **Key Read Endpoints:**
  - `channels.list(part=contentDetails, mine=true)` (1 unit) -> get `contentDetails.relatedPlaylists.likes` (`LL...`).
  - `playlists.list(part=snippet,contentDetails, mine=true)` (1 unit) -> list user's YouTube Music playlists.
  - `playlistItems.list(part=snippet,contentDetails, playlistId=...)` (1 unit/page) -> fetch tracks.
  - `videos.list(part=snippet,topicDetails,contentDetails, id=...)` (1 unit/batch of 50) -> inspect `snippet.categoryId` (`10` = Music) and topic details.
  - `search.list(...)` (100 units/call — use sparingly! Prefer Last.fm/MusicBrainz for candidate discovery, then resolve the single winning track's YouTube video ID only when needed or on Save).
- **Key Write Endpoints (Voice Feedback "Save Song"):**
  - `videos.rate(id=<videoId>, rating=like)` (**50 units**) — requires `https://www.googleapis.com/auth/youtube` or `https://www.googleapis.com/auth/youtube.force-ssl`.
  - `playlistItems.insert(part=snippet, ...)` (**50 units**) — adds `<videoId>` to `"Alexa Morning Discography"` playlist; requires the same scope.

---

## 2. Music Discovery, Anti-AI Filter & Official Previews

- **Candidate Discovery:**
  - **Last.fm API** (`track.getSimilar`, `artist.getSimilar`, `artist.getTopTracks`, `track.getInfo`) — free API key, great for similarity graph + real listener/scrobble counts.
  - **ListenBrainz API** (`api.listenbrainz.org` + `labs.api.listenbrainz.org`: session-based `similar-artists`, `lb-radio`, `explore/fresh-releases`) — 100% free open data, **no API key needed** (requires polite `User-Agent` header + MBIDs).
  - **MusicBrainz API** (free, no key needed, requires polite `User-Agent` and <= 1 req/sec rate limit) — strong discography/label verification.
- **Anti-AI-Generated Song Filter:**
  - Require verified match on **iTunes Search API** (`https://itunes.apple.com/search?term=...&media=music&entity=song`) AND positive human artist/scrobble/release signals on Last.fm/MusicBrainz.
  - Reject tracks missing `previewUrl`, tracks matching known AI-slop keywords, or ultra-new zero-scrobble generic channels.
- **Audio Playback Source:**
  - `iTunes Search API` returns a direct HTTPS `.m4a` `previewUrl` (~30 seconds, no auth, free; supports fresh lookup via `https://itunes.apple.com/lookup?id=TRACK_ID`).
  - **Fallback:** `Deezer Public API` (`https://api.deezer.com/search?q=...`) returns a direct HTTPS `.mp3` 30-second `preview` URL (**Note:** Deezer `dzcdn.net` preview URLs embed short-lived `hdnea` / `exp=` tokens that expire in 15 min to a few hours—store `deezerTrackId` and refresh via `https://api.deezer.com/track/{id}` on-demand at playback!).

---

## 3. Alexa Skills Kit (ASK SDK v2 for Java)

- **Hosting:** Private Alexa Skill (Developer Console, stays in **Development** mode—enabled on your Echo devices signed into the same Amazon account, $0).
- **Triggering at Wake-Up:** Alexa Scheduled Routine -> **Customized Action** -> `"open morning dj"` (or `"ask morning dj to play today's song"`).
- **30-Second Preview Looping (2x–3x):**
  1. `LaunchRequestHandler` fetches today's slate from DynamoDB, resets `loopCount = 1` for active track, speaks short DJ intro, and sends `AudioPlayer.Play` (`PlayBehavior.REPLACE_ALL`) with a token encoding `date|slotIndex|loopCount` (e.g., `2026-12-05|PRIMARY|1`).
  2. `PlaybackNearlyFinishedHandler` inspects the token; if `loopCount < maxLoops` (e.g., `3`), it sends `AudioPlayer.Play` with `PlayBehavior.ENQUEUE`, same `previewUrl`, `expectedPreviousToken`, and `loopCount + 1`.
  3. After loop 3 finishes, playback stops cleanly (or plays a short sign-off chime if configured).
- **Voice Feedback Handlers:**
  - `AMAZON.NextIntent` + custom `ChangeSongIntent` (`"change the song"`, `"different vibe"`): No invocation name needed while audio is playing (`"Alexa, next"`). Logs `SKIPPED` for `PRIMARY` in DynamoDB and sends `AudioPlayer.Play` (`PlayBehavior.REPLACE_ALL`) for `BACKUP_DIFFERENT_VIBE` (`loopCount = 1`).
  - Custom `SaveSongIntent` (`"save this song"`, `"save it to my discography"`, `"I like this song"`): Reads currently playing track from DynamoDB -> calls YouTube Data API (`videos.rate` + `playlistItems.insert`) -> sends Telegram notification -> speaks confirmation (`"Saved to your YouTube Music likes, Morning Discography playlist, and sent to your Telegram."`).
  - Required standard `AudioPlayer` intents: `AMAZON.PauseIntent`, `AMAZON.ResumeIntent`, `AMAZON.StopIntent`, `AMAZON.CancelIntent`, `AMAZON.PreviousIntent`, `PlaybackFailed`, `System.ExceptionEncountered`.

---

## 4. AWS Always Free Tier Configuration

- **Region:** `ap-south-1` (Mumbai) is supported for custom Alexa Skills (`en-IN` / global) and keeps Lambda, DynamoDB, EventBridge, and SSM in one low-latency region (note: Alexa-*Hosted* skills managed by Amazon default to `eu-west-1` for `EU`/`IN`, whereas our own AWS account Custom Lambda can use `ap-south-1`).
- **AWS Lambda (Java 21 + ARM64 + SnapStart):** 1M requests/month + 400,000 GB-sec/month permanently free; **SnapStart has $0 extra surcharge** on managed Java 21 runtime and supports `arm64` (~20% compute discount). Must point Alexa Skill ARN to a **published version/alias** (e.g., SAM `AutoPublishAlias: live`), not `$LATEST`, and avoid freezing request state or expiring OAuth tokens in static `Init` fields. Keep dependencies lean (no Spring Boot—plain ASK SDK + `java.net.http.HttpClient` + Jackson + AWS SDK v2 `UrlConnectionHttpClient`).
- **Amazon EventBridge Scheduler:** 14M invocations/month permanently free.
- **Amazon DynamoDB:** Always Free **only in Provisioned Capacity mode** (up to 25 RCU / 25 WCU + 25 GB). Use e.g. `2 RCU / 2 WCU` per table (or single-table design with `5 RCU / 5 WCU`).
- **AWS SSM Parameter Store (Standard Parameters):** Free for storing OAuth tokens, Last.fm key, and Telegram Bot Token.

---

## 5. Telegram Bot API (100% Free Notification Channel)

- **Endpoint:** `POST https://api.telegram.org/bot<BOT_TOKEN>/sendMessage`
- **Cost:** $0 forever, no 24-hour window, no template approval needed.
- **Setup:** Message `@BotFather` -> `/newbot` -> get `BOT_TOKEN`, send `/start` to your bot, fetch your `chat_id` via `getUpdates`.
- **Saved Song Message Template (MarkdownV2 / HTML):**

```html
🎵 <b>Morning DJ — Saved to Your Discography!</b>

<b>Track:</b> {song_title}
<b>Artist:</b> {artist_name}
<b>Vibe / Genre:</b> {genre_or_mood}
<b>Picked Because:</b> {reason_summary}

✅ Liked on YouTube Music
✅ Added to <i>Alexa Morning Discography</i>

▶️ <a href="https://music.youtube.com/watch?v={youtube_video_id}">Listen Full Song on YouTube Music</a>
```

---

## 6. Architecture Diagrams & Workspace Conventions

- **Project Folder:** `C:\Users\kusha\.gemini\antigravity\scratch\morning-dj` (working name: **Morning DJ**).
- **Docs & Diagrams Folder:** `docs/` holds all markdown docs (`MEMORY.md`, `KNOWLEDGE_BASE.md`, `MISTAKES.md`, `TODO.md`, `TESTS.md`), and `docs/architecture-diagrams/` contains both PNG visuals and Mermaid source (`README.md`).
- **Local Toolchain Note:** `mvn -version` uses `C:\Program Files\Eclipse Adoptium\jdk-11.0.2` by default; `C:\Program Files\Eclipse Adoptium\jdk-25.0.2.10-hotspot` is also installed (and supports `--release 21` compilation for AWS Lambda `java21`).
- **Regenerating Diagrams:** The `image-generator` subagent writes `.jpg` files into the conversation artifact directory and has no filesystem tools; convert/save the generated `.jpg` into `docs/architecture-diagrams/*.png` using PowerShell `.NET System.Drawing`.

---

## 7. Standard Engineering Patterns & Edge-Case Matrix

| Edge Case | Standard Pattern Used |
| :--- | :--- |
| AWS Lambda runs in UTC while user wakes up in IST (`2:00 AM IST` = previous UTC day!) | Inject `java.time.Clock` configured with explicit `ZoneId` (e.g., `Asia/Kolkata`) for all `DailySlate` date keys and cooldown math. |
| User says `"save this song"` twice or Alexa retries | Idempotent `SaveSongIntent` checks `SAVED` flag in DynamoDB before calling `playlistItems.insert` or sending a duplicate Telegram message. |
| User says `"Alexa, next"` more than once | Explicit slot state machine transitions `PRIMARY -> BACKUP_2 -> BACKUP_3 -> graceful spoken end`. |
| Malformed/missing `AudioPlayer` token or missing today's `DailySlate` | Safe token parser falls back to `(today, PRIMARY, 1)`; if today's slate is missing, fall back to most recent unskipped slate or safe default track. |
| iTunes/Last.fm/MusicBrainz rate limits (`429`) or timeouts | `HttpClient` with explicit connect/request timeouts, bounded retry with backoff, and Chain-of-Responsibility fallback (`iTunes -> Deezer`). |
| Special characters (`&`, `<`, `>`, emojis) in song titles | Strict HTML escaping for Telegram `parse_mode=HTML` and SSML escaping (`&`, `<`, `>`) for Alexa spoken responses! |

