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

## 2. Music Discovery, Anti-AI Filter & Official Previews (Implemented in `core`)

- **Shared Text & Key Normalization (`TrackTextNormalizer` + `TrackCandidate`):**
  - Strips YouTube noise tags (`[Official Audio]`, `(Lyrics)`, `4K`, `- Topic`), excludes karaoke/tribute versions in catalog scoring, and provides one canonical `artist::title` key (`TrackCandidate.normalizeKey`) used across history deduplication and cooldown checks.
- **Candidate Discovery (`LastFmDiscoveryClient`):**
  - Calls `track.getSimilar` per seed track with automatic fallback to `artist.getTopTracks` when track similarity returns empty, then enriches metadata via `track.getInfo` (`listeners`, `album`, `toptags`) while preserving any inline listener/playcount stats if `track.getInfo` fails.
  - **ListenBrainz API** (`api.listenbrainz.org` + `labs.api.listenbrainz.org`: session-based `similar-artists`, `lb-radio`, `explore/fresh-releases`) — 100% free open data planned as a secondary discovery provider.
  - **MusicBrainz API (`MusicBrainzClient`):** Free, requires polite descriptive `User-Agent` and `RateLimiter` (`<= 1 req/sec`, configured at 1.1s spacing). Queries `/ws/2/recording/` with Lucene quote & backslash sanitization (`\` and `"` stripped) and verifies `score >= 70` plus non-empty `releases`.
- **Anti-AI-Generated Song Filter (`AntiAiFilter`):**
  - Rejects tracks matching word-bounded AI-slop signatures (`\b(suno|udio|boomy|aiva)\b`, `\bai[- ]?(generated|cover|song|music|artist|version)\b`, guarding against false positives like `"Studio"`), enforces human listener threshold (`DEFAULT_MIN_LISTENERS = 1_000`), requires verified HTTPS preview, and checks `ReleaseVerifier`.
- **Audio Playback Source (`ItunesPreviewResolver`, `DeezerPreviewResolver`, `ChainedPreviewResolver`):**
  - `iTunes Search API` returns direct HTTPS `.m4a` `previewUrl` (~30s, free) and supports refresh via `/lookup?id=TRACK_ID`.
  - **Fallback:** `Deezer Public API` returns HTTPS `.mp3` `preview` URL; stores `(DEEZER, trackId)` so `/track/{id}` can refresh expiring `dzcdn.net` `hdnea` signed URLs on demand.
  - Shared `PreviewHttpSupport` avoids duplicate search loops and uses `ResilientHttpClient` (bounded exponential backoff on `429`/`5xx`/`IOException` honoring capped `Retry-After`, no retries on terminal `4xx`).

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
- **Local Toolchain Note:** Windows default `PATH` uses `JDK 11.0.2` unless `JAVA_HOME` is set. Verified **JDK 27** (`C:\Program Files\Java\jdk-27`) compiling `--release 21` across the 4-module Maven reactor (`mvn clean package`, `82` tests passing + shaded Lambda JARs); JDK 25 & 20 are also present. Keep `<maven.compiler.release>21</maven.compiler.release>` in `pom.xml` for AWS Lambda `java21` SnapStart compatibility.
- **Offline Testing Architecture (`core` & Lambdas):** Use dependency-injected interfaces (`HttpTransport`, `Sleeper`, `Clock`, `ReleaseVerifier`, `TasteSeedSource`) and lazy `LazyAwsClients` static holder classes inside Lambda handlers (`RecommenderLambdaHandler`, `MorningDjStreamHandler`) rather than reflection proxies/Mockito or eager SDK client `<clinit>` fields so tests run offline without `AWS_REGION` and production Lambdas stay lean for SnapStart.
- **Implemented Modules & Packages (Slices 1–6):** `com.morningdj.core.{domain,state,port,http,notify,preview,discovery,recommender,youtube,aws,util}`, `com.morningdj.recommender`, and `com.morningdj.alexa` (see [docs/HISTORY.md](HISTORY.md) & [docs/TESTS.md](TESTS.md)).
  - `YouTubeOAuthClient`: instance-scoped synchronized Bearer cache with 60s expiry margin + automatic `401` retry invalidation in `YouTubeApiSupport` and `NotificationSender` alert on `invalid_grant` (never static-cached for SnapStart safety).
  - `YouTubeLibraryReader`: filters `LL` likes via batched `videos.list` (`categoryId == "10"`) and user playlists via `playlists.list` + `playlistItems.list`.
  - `YouTubeHttpFeedbackWriter` + `RecommenderEngine`: checks cached `youtubeVideoId` first to avoid 100-unit `search.list` calls, auto-creates private `"Alexa Morning Discography"` playlist once if absent, enforces 30-day cooldown + Pick #1 vs. Backup #2 genre separation + comfort Backup #3 fallback + idempotent `generateAndPersistTodaySlate`.
  - `DynamoDbTrackRepository` + `AwsRuntimeConfigLoader`: single-table `MorningDj` design (`PK=SLATE#yyyy-MM-dd` / `PK=SLATE#LATEST` / `PK=HISTORY`), zero table `Scan` calls, standard `PutItem` conditions instead of costly 2x-WCU transactions, `UrlConnectionHttpClient` (excluding Netty/Apache HTTP bloat), Env Var -> AWS SSM Parameter Store precedence, and `DynamoDbRepositoryException` context wrapping.
  - `RecommenderLambdaHandler` & `MorningDjStreamHandler`: Lean Lambda uber-JARs (`maven-shade-plugin`, `ask-sdk-core` + `ask-sdk-lambda-support` via `CustomSkillBuilder` rather than umbrella `ask-sdk` to omit servlet/AWS-v1/Apache dependencies). `MorningDjSkillService` keeps wake-up `LaunchRequest` free of unnecessary YouTube/Telegram SSM calls via a lazy `SaveClients` supplier, refreshes expiring Deezer preview URLs dynamically on launch/fallback, emits directive-only `ENQUEUE` on `PlaybackNearlyFinished`, and includes `en-IN.json` / `en-US.json` interaction models + `skill-manifest.json` verified directly against ASK handlers in JUnit 5.
  - **CloudWatch Structured Logging & Typed Exceptions (`LogDiagnostics`, `[MDJ-*]`):** All HTTP retries (`[MDJ-HTTP-*]`), preview lookups (`[MDJ-PREVIEW-*]`), discovery APIs (`[MDJ-LASTFM-*]`, `[MDJ-MB-*]`), Alexa tokens (`[MDJ-TOKEN-*]`), recommender selection (`[MDJ-REC-*]`), Telegram (`[MDJ-TG-*]`), YouTube (`[MDJ-YT-*]` + `YouTubeApiException`), DynamoDB (`[MDJ-DDB-*]`), and SSM (`[MDJ-SSM-*]`) emit single-line `[MDJ-*]` logs via `LogDiagnostics` with query keys and `/bot<token>/` segments automatically redacted.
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

