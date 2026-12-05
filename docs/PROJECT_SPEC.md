# Morning DJ — Pre-Development Specification & Mistake-Prevention Blueprint

Last Updated: 2026-12-05  
Status: **Planning Complete / Pre-Development Audit** (0 production Java classes written yet)

---

## 1. What We Are Actually Trying to Achieve

**Morning DJ** is a **$0/month, 100% official-API, serverless Java 21** daily music discovery and wake-up alarm system built for **YouTube Music + Amazon Echo (Alexa) + Telegram**.

Every day, it solves one core routine without requiring an always-on home PC, Amazon Music Unlimited, or risky scraping tools:
1. **Learns your real music taste overnight** from your **YouTube Music** liked songs (`LL`) and playlists via the official **YouTube Data API v3**.
2. **Discovers fresh, real human songs** (zero AI-generated slop) via **Last.fm** and **MusicBrainz**, verifies playable **official HTTPS 30-second previews** via **iTunes Search API** (primary) and **Deezer Public API** (fallback), and stores **3 daily picks** in **Amazon DynamoDB** (`MorningDjDailySlate`):
   - **Pick #1 (`PRIMARY`):** Highest wake-up match score.
   - **Backup #2 (`BACKUP_DIFFERENT_VIBE`):** Explicitly selected from a **different genre/energy cluster** than Pick #1 so saying *"change the song"* shifts the mood immediately.
   - **Backup #3 (`BACKUP_FALLBACK`):** Safe familiar fallback if playback fails or Backup #2 is also skipped.
3. **Wakes you up on Amazon Echo** via an **Alexa Scheduled Routine** triggering a **Private Alexa Skill (`alexa-lambda`, ASK SDK v2)** that speaks a short greeting and loops the 30-second preview **2x–3x**.
4. **Captures hands-free morning voice feedback** while half-asleep:
   - **`"Alexa, next"` / `"change the song"`:** Marks the active track `SKIPPED` in DynamoDB and immediately plays **Backup #2** (different vibe), looped 2x–3x.
   - **`"Alexa, ask Morning DJ to save this song"`:** Likes the track on YouTube Music (`videos.rate`), adds it to a dedicated playlist (e.g., `"Alexa Morning Discography"` via `playlistItems.insert`), marks it `SAVED` idempotently in DynamoDB, and sends a formatted card + full YouTube Music link to **Telegram** (`$0` forever).

---

## 2. Hard Constraints & Non-Negotiables

| Constraint | Rule | Source |
| :--- | :--- | :--- |
| **Zero Ban Risk** | **Official APIs only.** Never use `yt-dlp`, Seal, browser cookies, or unofficial private endpoints. | [GEMINI.md](../GEMINI.md) |
| **Zero AI Slop** | Reject any candidate lacking verified real-artist/release signals (iTunes/Deezer + Last.fm/MusicBrainz) or playable HTTPS preview URL. | [KNOWLEDGE_BASE.md](KNOWLEDGE_BASE.md) |
| **$0/Month AWS Always Free Tier** | Java 21 Lambdas (`recommender-lambda`, `alexa-lambda`), EventBridge Scheduler, SSM Standard Parameters, CloudWatch Logs **7-day retention**, and DynamoDB in **Provisioned Capacity** mode (`<= 25 RCU / 25 WCU` total — **never On-Demand**). | [GEMINI.md](../GEMINI.md), [infra/README.md](../infra/README.md) |
| **Secrets Hygiene** | Never commit OAuth tokens, client secrets, API keys, or Telegram tokens to Git. Use env vars / AWS SSM Parameter Store. | [GEMINI.md](../GEMINI.md), [.gitignore](../.gitignore) |
| **Git & Docs Discipline** | Never push directly to `main` (or `master`); cut a feature branch, audit `git status` + `git diff --cached --stat`, sync docs + [HISTORY.md](HISTORY.md) in every commit, open a type-tailored PR, post detailed review comments, and merge via `--merge --delete-branch`. | [GEMINI.md](../GEMINI.md), [project-rules.md](../.agents/rules/project-rules.md) |

---

## 3. End-to-End System Flow & State Machine

Visual diagrams and editable Mermaid sources live in [architecture-diagrams/README.md](architecture-diagrams/README.md).

### Phase A — Nightly Recommender Pipeline (`recommender-lambda`, ~2:00 AM IST via EventBridge)
1. **Timezone-Safe Date Key:** Compute today's slate date using an injected `java.time.Clock` pinned to the user's `ZoneId` (e.g., `Asia/Kolkata`), because `2:00 AM IST` is `20:30 UTC` of the previous calendar day.
2. **Idempotency Check:** Check `MorningDjDailySlate` for today's date key so duplicate EventBridge triggers do not overwrite an already-active or interacted slate.
3. **Taste Ingestion (`YouTubeLibraryReader`):**
   - `channels.list(part=contentDetails, mine=true)` -> retrieve `LL` Likes playlist ID.
   - `playlists.list` + `playlistItems.list` -> retrieve explicit YT Music playlists and liked items.
   - `videos.list(part=snippet,topicDetails,contentDetails)` -> **filter out non-music YouTube videos** by requiring `categoryId == "10"` (Music) for `LL` items, and normalize noisy titles (`[Official Audio]`, `(Lyrics)`, `4K`).
4. **Discovery & Anti-AI Filtering (`MusicDiscoveryProvider`, `AntiAiFilter`):**
   - Expand taste graph via **Last.fm** (`track.getSimilar`, `artist.getSimilar`, `artist.getTopTracks`, `track.getInfo`) and verify discography/artist legitimacy via **MusicBrainz** (`<= 1 req/sec`, polite `User-Agent`).
   - Reject tracks matching AI-slop keywords (`"AI generated"`, `"Suno"`, `"Udio"`, etc.) or zero/below-threshold human listener/scrobble counts.
5. **Preview Verification (`PreviewResolver`):**
   - Query **iTunes Search API** (`.m4a` HTTPS `previewUrl`) first; fall back to **Deezer Public API** (`.mp3` HTTPS `preview`) if needed. Drop any candidate without a valid HTTPS preview URL.
6. **Slate Selection & Cooldown Filtering:**
   - Read `MorningDjTrackHistory` from DynamoDB to exclude tracks played within the cooldown window (e.g., 30 days) or previously marked `SKIPPED`.
   - Select **Pick #1** (`PRIMARY`), **Backup #2** (`BACKUP_DIFFERENT_VIBE`, guaranteed different genre/energy cluster), and **Backup #3** (`BACKUP_FALLBACK`).
   - Persist the `DailySlate` to `MorningDjDailySlate` (`Provisioned` DynamoDB).

### Phase B — Morning Wake-Up Playback (`alexa-lambda`, ~7:00 AM IST via Alexa Routine)
- **Trigger:** Alexa Scheduled Routine -> Customized Action `"open morning dj"`.
- **`LaunchRequestHandler`:**
  - Load today's `DailySlate` from `MorningDjDailySlate` (if missing, fall back gracefully to the latest valid unskipped slate or a clear spoken fallback message).
  - Emit short SSML-escaped DJ intro + `AudioPlayer.Play` (`PlayBehavior.REPLACE_ALL`) for `PRIMARY` with stream token `yyyy-MM-dd|PRIMARY|1`.
- **`PlaybackNearlyFinishedHandler` (2x–3x Preview Loop):**
  - Parse stream token `date|slot|loopCount` defensively (recover cleanly from null/malformed tokens).
  - If `loopCount < maxLoops` (default `3`), emit **only** `AudioPlayer.Play` (`PlayBehavior.ENQUEUE`) with `expectedPreviousToken = currentToken` and `loopCount + 1`.
  - When `loopCount >= maxLoops`, emit no further enqueue directives so playback ends cleanly.

### Phase C — Voice Feedback State Machine (`alexa-lambda`)
- **Slot Transitions:** `PRIMARY -> BACKUP_2 (BACKUP_DIFFERENT_VIBE) -> BACKUP_3 (BACKUP_FALLBACK) -> graceful spoken end`.
- **Change / Skip (`AMAZON.NextIntent`, `ChangeSongIntent`):**
  - Mark current active slot `SKIPPED` in DynamoDB.
  - Advance state machine to next slot and emit `AudioPlayer.Play` (`PlayBehavior.REPLACE_ALL`, `loopCount = 1`).
  - If all 3 slots are exhausted, respond gracefully without crashing.
- **Save Song (`SaveSongIntent`):**
  - Read active slot from DynamoDB. **Idempotency guard:** if `SAVED` flag is already true for today's active slot, return spoken confirmation immediately without duplicate playlist insertion or duplicate Telegram notification.
  - Resolve `youtubeVideoId` (from cached DynamoDB record, or `search.list` cached immediately so 100-unit searches are not repeated).
  - Call `YouTubeFeedbackWriter.likeVideo` (`videos.rate`, 50 units) and `addToDiscographyPlaylist` (`playlistItems.insert`, 50 units).
  - Call `TelegramNotificationSender` (`parse_mode=HTML`, escaping `&`, `<`, `>`); log non-2xx errors without failing Alexa speech.
  - Mark `SAVED` in DynamoDB and speak confirmation.
- **Safety Intents:**
  - `PlaybackFailedHandler`: Switch smoothly to `BACKUP_FALLBACK` (`BACKUP_3`).
  - Standard intents (`AMAZON.PauseIntent`, `AMAZON.ResumeIntent`, `AMAZON.StopIntent`, `AMAZON.CancelIntent`, `AMAZON.PreviousIntent`, `System.ExceptionEncountered`): Handled cleanly with valid `AudioPlayer.Stop` / recovery responses.

---

## 4. Target Module & Package Structure

Root parent POM: [pom.xml](../pom.xml) (`com.morningdj:morning-dj-parent:0.1.0-SNAPSHOT`, `<maven.compiler.release>21</maven.compiler.release>`, JUnit 5 `5.11.4`).

| Module | Artifact | Purpose |
| :--- | :--- | :--- |
| `core` | `com.morningdj:core` | Immutable `record` domain models (`TrackCandidate`, `DailySlate`, `PlaybackState`, `FeedbackAction`, `TasteProfile`), core interfaces (`MusicDiscoveryProvider`, `PreviewResolver`, `TrackRepository`, `NotificationSender`), YouTube/Last.fm/MusicBrainz/iTunes/Deezer/Telegram clients, Anti-AI filter, recommender engine, and `DynamoDbRepository`. |
| `recommender-lambda` | `com.morningdj:recommender-lambda` | AWS Lambda handler invoked nightly by EventBridge Scheduler to compute and persist `DailySlate`. |
| `alexa-lambda` | `com.morningdj:alexa-lambda` | ASK SDK v2 AWS Lambda handler for `LaunchRequest`, `AudioPlayer` loop/failure events, and voice feedback intents + `interaction-model/` JSON. |
| `infra` | N/A (IaC) | AWS SAM (`template.yaml`) / CloudFormation defining Provisioned DynamoDB tables (`MorningDjDailySlate`, `MorningDjTrackHistory`), Lambdas, EventBridge schedule, SSM parameter refs, and 7-day CloudWatch log retention. |

---

## 5. External APIs, Quotas & AWS Design Constraints

| Service | Usage & Auth | Free-Tier / Quota Limits | Guardrails |
| :--- | :--- | :--- | :--- |
| **YouTube Data API v3** | OAuth 2.0 (`youtube.force-ssl` or `youtube` scope) | `10,000` units/day free (`list` = 1 unit, `videos.rate` = 50, `playlistItems.insert` = 50, `search.list` = **100**) | Filter `LL` by `categoryId == "10"`; minimize `search.list` calls and cache `youtubeVideoId` in DynamoDB. |
| **Last.fm API** | Free API key | Rate-limited public API | Explicit HTTP timeouts + bounded backoff on `429`/`5xx`. |
| **MusicBrainz API** | No key required | **<= 1 req/sec**, descriptive `User-Agent` required | Enforce client-side throttling / polite `User-Agent`. |
| **iTunes Search & Deezer** | Public REST, no auth | Direct HTTPS 30s `.m4a` / `.mp3` preview URLs | Chain-of-Responsibility fallback (`iTunes -> Deezer`). |
| **Telegram Bot API** | `BOT_TOKEN` + `CHAT_ID` | `$0` forever, no template approval | Escape `&`, `<`, `>` for `parse_mode=HTML`; non-blocking error handling. |
| **Amazon DynamoDB** | AWS SDK v2 (`UrlConnectionHttpClient`) | Always Free up to `25 RCU / 25 WCU` + `25 GB` | **Must use `PROVISIONED` billing mode** (e.g., `<= 5 RCU / 5 WCU` per table). |
| **AWS Lambda (Java 21)** | `recommender-lambda`, `alexa-lambda` | 1M requests + 400k GB-sec/month | Keep dependencies lean (no Spring Boot) for fast Alexa cold starts; consider Lambda SnapStart. |

---

## 6. Pre-Development Mistake-Prevention Matrix (Read Before Coding)

These traps were identified across [MISTAKES.md](MISTAKES.md), [KNOWLEDGE_BASE.md](KNOWLEDGE_BASE.md), and [TESTS.md](TESTS.md) so they are prevented by design from day one:

1. **Google OAuth 7-Day Refresh Token Expiry Trap:** Leaving the Google Cloud OAuth Consent Screen in `"Testing"` mode causes refresh tokens to expire after 7 days. Keep the app personal/unverified in `"In Production"` mode (or build explicit token-refresh failure alerting via Telegram) before expecting hands-off operation.
2. **Alexa `PlaybackNearlyFinished` Speech Violation:** Alexa rejects `PlaybackNearlyFinishedRequest` responses that include `outputSpeech` or cards. `PlaybackNearlyFinishedHandler` must emit **only** `AudioPlayer.Play` (`ENQUEUE`).
3. **Alexa 8-Second Timeout on `SaveSongIntent`:** Calling DynamoDB + SSM + OAuth refresh + `search.list` + `videos.rate` + `playlistItems.insert` + Telegram sequentially on a cold Java Lambda can threaten Alexa's strict response window. **Prevention:** Pre-resolve `youtubeVideoId` for the 3 selected tracks during the nightly `recommender-lambda` run (300 quota units/night total) so `SaveSongIntent` never needs `search.list`, use `UrlConnectionHttpClient` + lean Jackson (no Spring Boot), set tight `HttpClient` timeouts, and evaluate AWS Lambda SnapStart.
4. **Preview URL Expiration Between 2:00 AM and 7:00 AM:** Prefer primary **iTunes** `.m4a` preview URLs (which do not carry short-lived expiry signatures); if a **Deezer** fallback URL expires or fails at playback time, handle `PlaybackFailed` gracefully (switch to Backup #3 or re-resolve URL).
5. **Alexa Skill Region Alignment:** Before provisioning `infra/`, confirm the Alexa Developer Console endpoint region required for your Amazon Echo account marketplace (e.g., `eu-west-1` vs `us-east-1` vs `ap-south-1` default mapping) so `alexa-lambda` and DynamoDB sit in a valid low-latency region.
6. **UTC vs. IST Date Boundary:** AWS Lambda runs in UTC (`02:00 IST` = `20:30 UTC` previous day). Every date lookup must use injected `Clock` with explicit `ZoneId` (`Asia/Kolkata`), never `LocalDate.now()`.
7. **SSML & HTML Injection Failures:** Song titles containing `&`, `<`, `>`, or quotes break Alexa SSML speech and trigger Telegram `400 Bad Request`. Centralize strict SSML and HTML escaping utilities in `core` and test them explicitly.
8. **Local Toolchain Mismatch (`JDK 11` vs `JDK 27` -> `--release 21`):** System `JAVA_HOME` is unset and `PATH` defaults to `JDK 11.0.2`, whereas `pom.xml` sets `<maven.compiler.release>21</maven.compiler.release>` for AWS Lambda `java21` compatibility. Always compile/test with `JAVA_HOME=C:\Program Files\Java\jdk-27` (verified `mvn clean test` passes).

---

## 7. Pre-Development Readiness Gates (Before Starting Phase 1 Code)

Before writing the first Java source file in `core`, confirm or resolve these items from [TODO.md](TODO.md) and [MEMORY.md](MEMORY.md):
- [x] **GitHub Branch Baseline:** `main` is the active GitHub default branch (PRs #1 and #2 merged cleanly); stale feature/legacy branches should stay cleaned up after PR merges.
- [/] **Local Java 21 Target Toolchain:** `C:\Program Files\Java\jdk-27` verified with `mvn clean test` (`--release 21` -> `BUILD SUCCESS`); set system `JAVA_HOME` globally so bare `mvn` does not pick JDK 11.0.2.
- [ ] **Product Preferences:** Confirm wake-up time, morning mood preference (upbeat vs. chill), loop count (`2x` vs `3x`), and target playlist name (`"Alexa Morning Discography"`).
- [ ] **External Accounts & Credentials (kept outside Git):**
  - Google Cloud Project + YouTube Data API v3 OAuth 2.0 refresh token
  - Last.fm developer API key
  - Telegram bot (`@BotFather`) `BOT_TOKEN` + personal `CHAT_ID`
  - AWS Free Tier account + `$1` billing alert + target region confirmed against Alexa Developer Console
  - Private Alexa Custom Skill (`Morning DJ`) created with `AudioPlayer` interface enabled
