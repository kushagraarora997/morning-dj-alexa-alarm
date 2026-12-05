# Architecture Options, Standard Patterns & Zero-Cost Enhancements — Morning DJ

Last Updated: 2026-12-05  
Status: **Architecture Research & Design Options (Pre-Phase 1)**

This document evaluates how to build **Morning DJ** **first-time right** with standard design patterns, lower implementation effort, `$0/month` AWS Always Free Tier compliance, and high-value zero-cost enhancements.

---

## 1. Architecture Deep Dive: What We Can Do Better Right Now (Zero Cost, Less Effort)

### 1.1 Store Immutable Track IDs & Refresh Expiring Preview URLs On Demand
- **Current Risk:** Caching `previewUrl` at `2:00 AM IST` and assuming it still works at `7:00 AM IST`.
  - **Deezer (`dzcdn.net`)** preview links carry short-lived signed `hdnea` + `exp=...` tokens that can expire within 15 minutes to a few hours (`403 Forbidden` by 7:00 AM).
  - **iTunes (`mzstatic.com`)** guidelines recommend looking up tracks dynamically by `trackId` rather than treating preview URLs as permanent database assets.
- **Better Pattern (Zero Cost):**
  - Store `(previewProvider, providerTrackId)` in `DailySlate` alongside the initial `previewUrl` (prefer **iTunes** primary since its URLs do not use short-lived `hdnea` expiry tokens).
  - If the chosen track uses **Deezer** (or if `PlaybackFailed` occurs), refresh a fresh signed preview URL in ~150 ms via `https://api.deezer.com/track/{id}` or `https://itunes.apple.com/lookup?id={id}` right before playback.

### 1.2 AWS Lambda Java 21 + `ARM64` + SnapStart (Published Alias)
- **Current Risk:** Java Lambda cold starts (JVM + Jackson + ASK SDK + AWS SDK v2) can reach 3–10+ seconds, threatening Alexa's ~8s response timeout.
- **Better Tech (Zero Cost):**
  - **AWS Lambda SnapStart on Java 21 managed runtime** has **$0 extra surcharge** and cuts cold-start latency from seconds down to a few hundred milliseconds via Firecracker snapshots.
  - **Run on `arm64` (Graviton):** Java 21 SnapStart supports `arm64`, giving ~20% compute duration savings inside the 400,000 GB-sec Always Free Tier.
  - **Critical SnapStart Rules:**
    1. SnapStart only works on a **published version/alias** (not `$LATEST`). Use SAM `AutoPublishAlias: live` and point Alexa Skill's endpoint ARN to `:live`.
    2. Initialize `Skill`, `ObjectMapper`, and AWS SDK clients statically, but never freeze request state or OAuth access tokens inside the snapshot—always fetch/check OAuth token freshness dynamically.
  - **Region Choice:** Hosting in **`ap-south-1` (Mumbai)** is supported for custom Alexa skills (`en-IN` / global) and keeps Lambda, DynamoDB, EventBridge, and SSM in one low-latency region.

### 1.3 Single-Table DynamoDB Design vs. Two Separate Tables
- **Current Plan:** Two tables (`MorningDjDailySlate` + `MorningDjTrackHistory`).
- **Better Option (Less Effort & Half the RCU/WCU Footprint):**
  - One **Provisioned** table (`MorningDj`, e.g., `5 RCU / 5 WCU` — only **20%** of the Always Free `25 RCU / 25 WCU` allowance):
    - Slate item: `PK = SLATE#2026-12-05`, `SK = METADATA` (plus optional `GSI` or fixed `SLATE#LATEST` pointer item so fallback lookups never need a full table `Scan`!).
    - Track history item: `PK = TRACK#<normalizedArtistTitleHash>`, `SK = HISTORY` (stores `lastPlayedAt`, `skipCount`, `saveCount`, `youtubeVideoId`).
    - **Why a `SLATE#LATEST` pointer item matters:** Avoiding `Scan` keeps read units predictable (`1 RCU`) and prevents cold-start fallback latency.
  - Keep a clean `TrackRepository` interface in `core` so DynamoDB remains swappable and easily unit-testable with an in-memory `FakeTrackRepository`.

### 1.4 Stronger Discovery Graph: Add ListenBrainz (Free, No API Key)
- **Current Plan:** Last.fm + MusicBrainz.
- **Better Option (Zero Cost, Higher Resilience):**
  - Add **ListenBrainz** (`api.listenbrainz.org` + `labs.api.listenbrainz.org`) as another `MusicDiscoveryProvider` strategy:
    - **100% free & open data** (MetaBrainz Foundation), **no API key needed** (just a polite `User-Agent` header).
    - Provides session-based similar artists (`/similar-artists/json`), **LB Radio** by artist/tags (`/1/lb-radio/artist/{mbid}`, `/1/lb-radio/tags`), and **Fresh Releases** (`/1/explore/fresh-releases`).
    - Reduces single-provider dependency if Last.fm rate-limits or lacks niche indie/regional tracks.

### 1.5 Dependency-Free Local HTTP Integration Testing
- Instead of pulling heavy WireMock/Spring test containers into `core` (which slows builds and bloats test setup), use Java's built-in `com.sun.net.httpserver.HttpServer` (`jdk.httpserver` module) or a tiny `HttpTransport` interface to run fast, deterministic API client tests in milliseconds.

---

## 2. Standard Design Patterns Blueprint (First-Time Right)

| Layer | Standard Pattern | Concrete Implementation in `morning-dj` |
| :--- | :--- | :--- |
| **Domain Data** | **Immutable Value Objects (`record`)** | `TrackCandidate`, `DailySlate`, `TrackSlot` (`PRIMARY`, `BACKUP_2`, `BACKUP_3`), `PlaybackToken`, `FeedbackAction`. |
| **Time & Determinism** | **Clock Injection** | Inject `java.time.Clock` (`ZoneId.of("Asia/Kolkata")`) into recommender, cooldown calculator, and Alexa handlers—never call `LocalDate.now()`. |
| **Taste & Discovery** | **Strategy + Composite Pipeline** | `List<MusicDiscoveryProvider>` (`LastFmDiscoveryProvider`, `ListenBrainzDiscoveryProvider`) merged & deduplicated by normalized `(artist, title)`. |
| **Preview Lookup** | **Chain of Responsibility** | `PreviewResolverChain`: `ITunesPreviewResolver` -> `DeezerPreviewResolver` -> reject if neither returns valid HTTPS audio. |
| **Anti-AI Verification** | **Specification / Predicate Chain** | `AntiAiTrackSpecification`: `hasCatalogMatch && meetsListenerThreshold && passesKeywordAndChannelCheck`. |
| **Alexa Playback** | **Explicit State Machine** | `SlotTransitionStateMachine`: `(PRIMARY, loop 1..3) -> (BACKUP_2, loop 1..3) -> (BACKUP_3, loop 1..3) -> ENDED`. Pure unit-testable Java class with zero AWS/ASK SDK coupling! |
| **Notifications & Storage** | **Ports & Adapters (Hexagonal)** | `TrackRepository`, `MusicFeedbackWriter`, `NotificationSender` interfaces in `core`, implemented cleanly in `core`/infra adapters. |
| **Resilience** | **Idempotency + Bounded Retry + Escaping** | `IdempotentSaveGuard` (`saved` flag check), `RetryPolicy` (max 2 retries with jitter on `429`/`5xx`), `SsmlEscaper`, `HtmlEscaper`. |

---

## 3. Tech Stack Alternatives Comparison

| Option | Effort | Monthly Cost | Cold Start / Ops | Verdict |
| :--- | :--- | :--- | :--- | :--- |
| **Java 21 + ARM64 + SnapStart + AWS SAM** *(Recommended)* | Low–Medium | **$0** (Always Free) | ~200–500 ms (SnapStart); single `template.yaml`; matches user's primary Java skill | **Best Choice** — idiomatic Java 21, zero ops, fast wake-up. |
| **Java 21 + GraalVM Native Image** | High | **$0** | ~50–150 ms, but painful reflection config for ASK SDK v2 + Jackson + AWS SDK v2 | **Skip** — SnapStart already solves cold starts for free with standard JVM builds. |
| **Python 3.12 / TypeScript Lambdas** | Low | **$0** | ~150–400 ms, smaller packages | **Not preferred** — user prefers Java 21; switching languages loses Java ecosystem familiarity. |
| **GitHub Actions Cron + Cloudflare Workers** | Medium | **$0** | GH Actions cron drifts 15–60+ min; splits cloud infra across 3 vendors | **Skip** — EventBridge Scheduler + AWS SAM keeps everything unified in one stack. |

---

## 4. High-Value, Zero-Cost Optional ("Non-Necessary") Features

All of these fit within existing `$0` quotas and can be added incrementally in small slices once the core MVP works:

1. **Alexa App & Echo Show Visual Album Card (`0` extra cost):**
   - Include `artworkUrl` (from iTunes/Deezer) in `DailySlate` and attach an ASK `StandardCard` on `LaunchRequest` / `SaveSongIntent` so Echo Show displays album art + song details, and the Alexa mobile app logs every morning song visually.
2. **"Why I Picked This" 1-Sentence Morning DJ Intro:**
   - Speak `reasonSummary` via SSML before playback (e.g., *"Good morning! Because you liked Midnight City, here is Today's Pick by..."*) — makes the alarm feel like a real personal radio DJ.
3. **Weekday vs. Weekend Mood Profile (via `Clock`):**
   - Pure logic on `LocalDate.getDayOfWeek()`: energetic/upbeat tags on Mon–Fri mornings; chill/acoustic/ambient vibes on Sat–Sun mornings.
4. **"What Song Is This?" (`IdentifySongIntent` / `AMAZON.HelpIntent`):**
   - Voice query that reads the active `DailySlate` slot from DynamoDB and speaks track title, artist, release year, and genre clearly.
5. **"Replay / Loop Again" (`AMAZON.RepeatIntent` / `AMAZON.LoopOnIntent`):**
   - Resets `loopCount = 1` on the current track if you need another 60–90 seconds to wake up.
6. **Proactive Failure & OAuth Expiry Alert on Telegram:**
   - If nightly `recommender-lambda` fails (e.g., YouTube OAuth token revoked/expired or zero candidates pass Anti-AI filter), immediately ping Telegram so you never wake up to silence unexpectedly.
7. **Sunday Weekly Morning Digest on Telegram:**
   - Every Sunday inside `recommender-lambda`, send a clean 1-message weekly summary (`played`, `saved`, `skipped`, top discovered genre) using data already stored in DynamoDB.
8. **Google Takeout Seed Importer (One-Time Offline CLI Utility):**
   - Optional local Java CLI in `core` to seed `MorningDjTrackHistory` from a downloaded Google Takeout YouTube Music JSON export so day-1 recommendations don't repeat songs you already overplayed in the past.

---

## 5. Recommended "First-Time Right" Build Order

1. **Merge open rules/docs branches to `master`** and verify local `JAVA_HOME` (JDK 21/25) runs `mvn test`.
2. **Slice 1 (`core` Pure Domain & State Machine):** Immutable models, `Clock`, `SlotTransitionStateMachine`, `PlaybackToken`, `SsmlEscaper`, `HtmlEscaper` + 100% offline unit tests.
3. **Slice 2 (`core` External Clients & Discovery):** `PreviewResolverChain` (iTunes + Deezer ID-refresh), `AntiAiTrackSpecification`, `LastFm` + `ListenBrainz` + `MusicBrainz` + `YouTubeLibraryReader` + `TelegramNotificationSender` tested against `jdk.httpserver` / fake transport.
4. **Slice 3 (`core` DynamoDB Single-Table Adapter):** `DynamoDbTrackRepository` implementing `TrackRepository` (`Provisioned`, `SLATE#LATEST` pointer, idempotent `markSaved`).
5. **Slice 4 (`recommender-lambda` + `alexa-lambda`):** Thin Lambda adapters wiring `core` + ASK SDK v2 handlers + interaction model JSON + full unit tests.
6. **Slice 5 (`infra/` SAM `template.yaml`):** `ARM64`, `SnapStart: ApplyOn: PublishedVersions`, `AutoPublishAlias: live`, `PROVISIONED` DynamoDB (`5 RCU / 5 WCU`), 7-day CloudWatch log retention, EventBridge cron -> deploy & verify in Alexa Simulator and real Echo.
