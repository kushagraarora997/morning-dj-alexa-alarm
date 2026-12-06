# Mistakes & Pre-Mortem Pitfalls Log

Purpose: Record every mistake, failed assumption, or trap encountered during planning, building, and testing so we never repeat it.

## Entry Format
- **Date:** YYYY-MM-DD
- **Context:** What we were trying to do
- **Mistake / Trap:** What went wrong or almost went wrong
- **Root Cause:** Why it happened
- **Rule / Prevention:** Concrete safeguard going forward

---

## Pre-Mortem Traps Identified During Planning (2026-12-05)

### 1. Assuming YouTube Data API v3 Exposes Watch History
- **Context:** Designing taste ingestion from YouTube Music.
- **Mistake / Trap:** Watch history (`HL` / history endpoint) was removed from YouTube Data API v3.
- **Root Cause:** Google deprecated programmatic watch history access for privacy reasons.
- **Rule / Prevention:** Never write code expecting `watchHistory` from YouTube Data API v3. Use `channels.list(mine=true)` -> `contentDetails.relatedPlaylists.likes` (`LL`), user playlists via `playlists.list` + `playlistItems.list`, and optional manual Google Takeout JSON import.

### 2. Treating YouTube Music Likes (`LL`) as Clean Music-Only Data
- **Context:** Reading liked songs from YouTube Music via the official YouTube Data API v3.
- **Mistake / Trap:** `LL` contains *all* liked YouTube videos (vlogs, tutorials, comedy), not only songs.
- **Root Cause:** YouTube Music shares its library backend with regular YouTube.
- **Rule / Prevention:** Always filter `LL` items by music category (`categoryId = 10`) and cross-verify against music metadata APIs (iTunes Search / MusicBrainz / Last.fm), plus prioritize explicit YT Music playlists.

### 3. Assuming Amazon Music Prime Works Like Spotify Premium for Alexa Automation
- **Context:** Planning how to play today's song on Echo using existing Amazon Prime.
- **Mistake / Trap:** Amazon Music Web API is closed/partner-only (no self-serve playlist mutation), and Amazon Music Prime locks Alexa to shuffle/station mode rather than guaranteed single-song playback.
- **Root Cause:** Amazon restricts playlist APIs and reserves exact on-demand playback for Music Unlimited.
- **Rule / Prevention:** Do not rely on Amazon Music API or Prime Alexa routines for exact dynamic track playback. Use a Private Alexa Skill (`AudioPlayer`) streaming verified official HTTPS preview URLs.

### 4. Suggesting `yt-dlp` / Seal Scraping for Cloud Automation
- **Context:** Exploring how to play full songs on Alexa.
- **Mistake / Trap:** Using Seal/`yt-dlp` in AWS Lambda / GitHub Actions breaks the "official API / zero ban risk" rule and quickly triggers YouTube cloud-IP bot blocks.
- **Root Cause:** Seal is an Android `yt-dlp` client, not an official server API, and cloud IPs are heavily rate-limited/flagged.
- **Rule / Prevention:** Never propose or integrate `yt-dlp`, Seal, or cookie scraping in this project.

### 5. Putting DynamoDB in On-Demand Mode on AWS Free Tier
- **Context:** Choosing free serverless storage for song history and today's picks.
- **Mistake / Trap:** Selecting DynamoDB On-Demand mode incurs per-request charges from request #1.
- **Root Cause:** AWS Always Free DynamoDB (25 RCU / 25 WCU) applies **only** to **Provisioned Capacity** mode.
- **Rule / Prevention:** Always provision DynamoDB tables with **Provisioned** billing mode (e.g., 5 RCU / 5 WCU, well under the 25-unit Always Free limit).

### 6. Expecting Voice Monkey or Alexa Reminders API to Launch Arbitrary Amazon Music Tracks
- **Context:** Evaluating ways to trigger dynamic songs on Echo.
- **Mistake / Trap:** Reminders API only does TTS text notifications; Voice Monkey triggers static routines or direct MP3 URLs, not silent dynamic Amazon Music commands.
- **Root Cause:** Alexa platform security blocks third-party APIs from issuing silent music-provider voice commands.
- **Rule / Prevention:** Use ASK SDK v2 `AudioPlayer` inside our own Private Alexa Skill for dynamic playback.

### 7. Expecting `image-generator` Subagent to Write Directly Into Project Workspace as PNG
- **Context:** Creating architecture diagram PNGs inside `architecture-diagrams/`.
- **Mistake / Trap:** `image-generator` always saves `.jpg` into the conversation artifact directory and has no filesystem tools to move or convert files into the project folder.
- **Root Cause:** Subagent capability limitation (`generate_image` outputs `.jpg` only to artifact dir).
- **Rule / Prevention:** After `image-generator` completes, verify the `.jpg` with `read_file` and convert/save it to `architecture-diagrams/*.png` from the parent agent.

### 8. Leaving Google Cloud OAuth Consent Screen in "Testing" Mode
- **Context:** Generating long-lived YouTube Data API v3 OAuth 2.0 refresh tokens for nightly `recommender-lambda` and `SaveSongIntent`.
- **Mistake / Trap:** Google Cloud OAuth apps left in `"Testing"` mode expire issued refresh tokens every 7 days, breaking headless cron runs weekly.
- **Root Cause:** Google security policy for Testing-status OAuth consent screens.
- **Rule / Prevention:** Set the personal OAuth app to `"In Production"` (unverified personal use) or handle refresh failures with an immediate Telegram alert so tokens do not silently expire.

### 9. Returning `outputSpeech` on Alexa `PlaybackNearlyFinished` or Exceeding Alexa's 8-Second Timeout
- **Context:** Designing `alexa-lambda` handlers for 2x–3x looping and `SaveSongIntent`.
- **Mistake / Trap:** Including `outputSpeech` or cards in a `PlaybackNearlyFinishedRequest` response causes Alexa to reject the directive; running cold YouTube `search.list` + `videos.rate` + `playlistItems.insert` + Telegram calls sequentially on `SaveSongIntent` risks exceeding Alexa's ~8s timeout.
- **Root Cause:** Strict ASK `AudioPlayer` protocol rules and synchronous voice response SLA.
- **Rule / Prevention:** Return directive-only (`AudioPlayer.Play` `ENQUEUE`) responses for `PlaybackNearlyFinishedHandler`, pre-resolve `youtubeVideoId` for the 3 daily picks in nightly `recommender-lambda`, keep Java dependencies lean (no Spring Boot), and keep Telegram failures non-fatal to the Alexa spoken confirmation.

### 10. Caching Deezer `preview` URLs From 2:00 AM for 7:00 AM Playback
- **Context:** Resolving fallback preview audio URLs during the nightly recommender job.
- **Mistake / Trap:** Deezer `dzcdn.net` preview URLs include short-lived signed `hdnea` + `exp=...` tokens that expire in 15 minutes to a few hours, causing `403 Forbidden` by morning wake-up time.
- **Root Cause:** CDN token-based anti-hotlinking expiration on Deezer preview streams.
- **Rule / Prevention:** Store `(previewProvider, providerTrackId)` in DynamoDB, prefer primary iTunes `.m4a` URLs, and refresh fresh preview URLs dynamically (`https://api.deezer.com/track/{id}` / `https://itunes.apple.com/lookup?id={id}`) at wake-up time when needed.

### 11. Enabling SnapStart While Pointing Alexa Skill to `$LATEST`
- **Context:** Configuring AWS Lambda SnapStart for fast Java 21 Alexa cold starts.
- **Mistake / Trap:** SnapStart does not apply to `$LATEST`; invoking `$LATEST` still incurs full JVM cold starts.
- **Root Cause:** Lambda SnapStart snapshots are only created for published Lambda versions / aliases.
- **Rule / Prevention:** Configure SAM `AutoPublishAlias: live` (with `SnapStart: ApplyOn: PublishedVersions`) and point the Alexa Skill endpoint ARN to the `:live` alias.

---

## Implementation Mistakes & Review Catches (Slices 1–3, 2026-12-05)

### 12. Valid Stale `PlaybackToken` Treated Like a Malformed Token in Slice 1
- **Context:** Implementing `SlotTransitionStateMachine.onPlaybackNearlyFinished` in Slice 1.
- **Mistake / Trap:** Initial code ran `parseOrDefault` blindly on all tokens, so an out-of-order valid token from a just-skipped slot (`PRIMARY|1`) after moving to `BACKUP_2` would emit `EnqueueLoop(BACKUP_2, PRIMARY|2)`.
- **Root Cause:** Conflated *corrupt/null* tokens (recover to active slot loop 1) with *valid stale-slot/stale-date* tokens (ignore race cleanly).
- **Rule / Prevention:** Always parse strictly first (`PlaybackToken.tryParse`); ignore valid tokens whose date or slot mismatches the current slate (`KeepPlaying`), and only fall back to loop #1 on `Optional.empty()`.

### 13. Duplicating Title Normalization Rules & Dropping Noise Stripping in `TrackCandidate.normalizeKey`
- **Context:** Slice 1 used basic whitespace collapsing in `TrackCandidate.normalizeKey`, then Slice 3 added `TrackTextNormalizer.normalizeForComparison`.
- **Mistake / Trap:** Having two separate normalizers meant `"M83 - Midnight City (Official Video)"` and `"Midnight City"` could produce different DynamoDB cooldown keys.
- **Root Cause:** Earlier domain type pre-dated the shared text normalizer and wasn't unified right away when Slice 3 landed.
- **Rule / Prevention:** Maintain a **single canonical normalization source** (`TrackCandidate.normalizeKey` delegates to `TrackTextNormalizer.normalizeForComparison` with blank-safe fallback). Never duplicate regex cleanup across classes.

### 14. Substring Matching AI Keywords (`"udio"` Inside `"Studio"`) & Unescaped `\` in Lucene Queries
- **Context:** Designing `AntiAiFilter` keyword detection and `MusicBrainzClient` `/ws/2/recording` queries.
- **Mistake / Trap:** Naive `.contains("udio")` rejects legitimate `"Live in Studio"` tracks, and stripping only `"` in MusicBrainz queries lets a trailing `\` escape the closing Lucene quote.
- **Root Cause:** Substring checks ignore word boundaries; Lucene treats `\` as an escape prefix inside quoted terms.
- **Rule / Prevention:** Always use word-bounded regexes (`\b(suno|udio|boomy|aiva)\b`) paired with positive false-positive test cases (`"Studio"`), and sanitize both `\` and `"` in MusicBrainz queries.

### 15. Unsanitized Request Headers, Multi-Value Response Header Truncation & Sleep Precision Loss
- **Context:** Building `HttpRequestData`, `JdkHttpTransport`, `RetryPolicy`, and `RateLimiter` in Slices 2–3.
- **Mistake / Trap:** Leaving null/blank keys or null values inside `HttpRequestData.headers()` throws NPE in `HttpRequest.Builder.header`; keeping only `values.get(0)` drops multi-value headers; `Thread.sleep(d.toMillis())` truncates sub-millisecond waits to zero.
- **Root Cause:** Over-trusting caller maps and Java 8 sleep signatures instead of Java 21 `Thread.sleep(Duration)`.
- **Rule / Prevention:** Filter null/blank header keys and null values in canonical constructors, join multi-value response headers with `", "`, use Java 21 `Thread.sleep(Duration)`, and mask/omit query secrets (`api_key`, Telegram bot token) from all log statements.

### 16. Letting Handoff Docs (`AGENT_README.md`, `KNOWLEDGE_BASE.md`) Lag Behind New Code Slices
- **Context:** Shipping Slices 1–3 quickly while focusing on `HISTORY.md`, `TODO.md`, `TESTS.md`, and `MEMORY.md`.
- **Mistake / Trap:** `AGENT_README.md` still claimed `"Zero production Java classes written yet"` and `KNOWLEDGE_BASE.md` still referenced JDK 25 after Slices 1–3 landed with 56 tests.
- **Root Cause:** Incomplete post-slice doc audit checklist.
- **Rule / Prevention:** Include `AGENT_README.md` and `docs/KNOWLEDGE_BASE.md` whenever phase status, packages, API behaviors, or toolchain versions change.

### 17. Eagerly Building AWS SDK v2 Clients in Static Fields Breaks Offline Loading Without `AWS_REGION`
- **Context:** Implementing `RecommenderLambdaHandler` and `MorningDjStreamHandler` for SnapStart (`Slice 6`).
- **Mistake / Trap:** Putting `AwsClientsFactory.createDynamoDbClient()` / `createSsmClient()` directly in `static final` handler fields triggers `SdkClientException: Unable to load region from any of the providers in the chain` inside `<clinit>` whenever offline machines lack `AWS_REGION`—even when instantiating a unit-test constructor.
- **Root Cause:** AWS SDK v2 builders eagerly resolve credentials/region during `build()`.
- **Rule / Prevention:** Wrap shared AWS SDK v2 clients inside a private nested `LazyAwsClients` holder class (initialized on first runtime invocation inside AWS while staying zero-overhead for offline dependency-injected unit tests), and use explicit `com.amazon.ask.builder.CustomSkillBuilder` with lean `ask-sdk-core` + `ask-sdk-lambda-support` instead of umbrella `ask-sdk` to avoid servlet/AWS-v1/Apache bloat.


