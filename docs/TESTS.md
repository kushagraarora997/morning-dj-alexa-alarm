# Test Plan & Verification Matrix — Morning DJ

Core Slices 1–5 (`core` domain, state machine, ports, HTTP client, Telegram notifier, iTunes/Deezer preview chain, Last.fm/MusicBrainz discovery, `AntiAiFilter`, `RecommenderEngine`, official YouTube Data API v3 OAuth/LibraryReader/FeedbackWriter, single-table `DynamoDbTrackRepository`, `AwsRuntimeConfigLoader`, and `LogDiagnostics`/typed exceptions) pass **72 JUnit 5 tests** across 18 suites (`mvn clean test`, `0` failures, `0` errors, `0` skipped). Remaining items map to Lambda handlers, AWS SAM infra, and live E2E verification.

---

## 1. Unit Tests (`core` module — JUnit 5 + Pure Fake Transports)

### 1.0 Core Domain, State Machine & Escapers (Slice 1–3 — JUnit 5)
- [x] `DailySlateTest` (5 tests): rejects matching `genreCluster` between Pick #1 and Backup #2, rejects non-HTTPS preview URLs, preserves `SAVED` feedback when later marked skipped, enforces unmodifiable slot map, and verifies canonical `TrackCandidate.normalizeKey` consistency across noise tags
- [x] `PlaybackTokenTest` (13 tests): encodes/round-trips `yyyy-MM-dd|SLOT|loopCount`, enforces `loopCount >= 1`, safely recovers null/blank/malformed tokens via `parseOrDefault` without throwing
- [x] `SlateDateResolverTest` (8 tests): resolves `2026-12-04T20:30:00Z` to `2026-12-05` (`02:00 IST`, `WEEKEND_CHILL`) and verifies weekday/weekend mood mapping across all 7 days
- [x] `SlotTransitionStateMachineTest` (7 tests): launch + missing-slate handling, 3x preview loop cap (never loop 4), malformed/null token recovery, stale-date/stale-slot `KeepPlaying` guard, `PRIMARY -> BACKUP_2 -> BACKUP_3 -> stop` exhaustion, `PlaybackFailed -> BACKUP_3` recovery, and idempotent save (`alreadySaved` guard)
- [x] `TextEscapersTest` (2 tests): escapes `&`, `<`, `>`, `"`, `'` safely for Alexa SSML (`&apos;`) and Telegram HTML (`&#39;`), plus null/empty input handling
- [x] `ResilientHttpClientTest` (5 tests): `429` + capped `Retry-After`, exponential backoff on `IOException`, no retry on terminal `4xx`, `InterruptedException` flag restoration, and null/blank header sanitization in `HttpRequestData`
- [x] `TrackTextNormalizerTest` (2 tests): video/channel noise stripping (`[Official Audio]`, `(Lyrics)`, `4K`, `- Topic`) and karaoke/tribute exclusion
- [x] `LogDiagnosticsTest` (2 tests): strips query API keys (`?api_key=`), redacts Telegram `/bot<token>/` path segments, collapses multiline log payloads, and describes null-message exceptions safely
- [x] `DiscoveryClientsTest` (3 tests): Last.fm `track.getSimilar` + `artist.getTopTracks` fallback + `track.getInfo` + inline listener preservation on `500`, plus rate-limited MusicBrainz verification with `\`/`"` Lucene sanitization and descriptive `User-Agent`
- [x] `DynamoDbTrackRepositoryTest` (4 tests): atomic idempotent `saveIfAbsent`, `SLATE#LATEST` newer-date preservation on historical updates, paginated cooldown/skipped exclusions, persistent `youtubeVideoId` cache, corrupt-item fallback, and `DynamoDbRepositoryException` context wrapping
- [x] `AwsRuntimeConfigLoaderTest` (3 tests): Env Var -> SSM fallback precedence, custom SSM prefix, default table/playlist resolution, and missing-key guard

### 1.1 YouTube Music Filter, OAuth & Writer (`YouTubeLibraryReaderTest`, `YouTubeOAuthClientTest`, `YouTubeHttpFeedbackWriterTest`)
- [x] Filters out non-music liked videos (`categoryId != "10"`, e.g., tech tutorials, vlogs)
- [x] Keeps music tracks (`categoryId == "10"`) and tracks from explicit YT Music playlists (plus automatic 401 token invalidation/retry and operational OAuth alert on `invalid_grant`)
- [x] Parses `"Artist - Title"` and `"Title (Official Video)"` cleanly by stripping noise tags (`[Official Audio]`, `(Lyrics)`, `4K`, `- Topic`)
- [x] Reuses cached YouTube video IDs before 100-unit `search.list`, calls `videos.rate`, and auto-creates/inserts into `"Alexa Morning Discography"` (plus structured `YouTubeApiException` surfacing HTTP status, endpoint path, and Google `reason` like `quotaExceeded`)

### 1.2 Anti-AI-Generated Song Filter (`AntiAiFilterTest` — 3 tests)
- [x] Rejects candidate missing both iTunes and Deezer catalog matches
- [x] Rejects candidate with zero/below-threshold Last.fm listeners or AI-slop keywords (`"AI generated"`, `"Suno"`, `"Udio"`, guarding false positives like `"Studio"`)
- [x] Accepts legitimate human track with verified release metadata + playable HTTPS `previewUrl`

### 1.3 Preview Resolver (`PreviewResolverTest` — 4 tests)
- [x] Returns HTTPS `previewUrl` from iTunes Search API when matched (rejecting `http://` & karaoke results)
- [x] Falls back to Deezer API when iTunes returns no results or no `previewUrl` (and supports `refreshPreview` by ID)
- [x] Rejects track cleanly when neither provider has a valid HTTPS preview URL

### 1.4 Recommendation Engine & Slate Diversity (`RecommenderEngineTest` — 2 tests)
- [x] Excludes tracks played within the cooldown window (e.g., last 30 days) anchored to `Clock` IST date
- [x] Excludes tracks previously marked `SKIPPED` / disliked
- [x] Guarantees **Backup #2** belongs to a **different genre/vibe cluster** than **Pick #1**
- [x] Always populates Pick #1, Backup #2, and Backup #3 when >= 3 valid distinct candidates exist (pre-resolving YouTube IDs via cache first and throwing `InsufficientCandidatesException` otherwise)

### 1.5 Telegram Notification Template (`TelegramNotificationSenderTest` — 4 tests)
- [x] Escapes special HTML characters (`<`, `>`, `&`, `"`, `'`) in track title/artist/genre/reason so Telegram API never returns `400 Bad Request`
- [x] Formats the full `https://music.youtube.com/watch?v=...` link (plus search-link fallback when video ID absent) and playlist confirmation cleanly
- [x] Handles HTTP non-2xx errors and network `IOException` gracefully without crashing caller or failing Alexa response

---

## 2. Lambda & Alexa Skill Handler Tests (`recommender-lambda`: 4 tests; `alexa-lambda`: 6 tests — JUnit 5)

### 2.0 Nightly Recommender Orchestration (`RecommenderOrchestratorTest` + `YouTubeTasteSeedSourceTest` — 4 tests)
- [x] Hydrates playable YouTube taste seed tracks up to limit while skipping unresolvable tracks
- [x] Executes idempotent nightly slate curation (`RecommenderLambdaHandler` JSON map IO + DynamoDB persistence)
- [x] Sends Telegram operational alert on zero seeds / curation failure while propagating `YouTubeOAuthException` without duplicate alerts

### 2.1 Wake-Up Launch & 3x Preview Loop (`MorningDjAlexaSkillTest`)
- [x] `LaunchRequestHandler` loads today's slate from DynamoDB, refreshes expiring Deezer URLs on demand, emits `AudioPlayer.Play` (`REPLACE_ALL`) with token `DATE|PRIMARY|1` and `StandardCard`
- [x] `PlaybackNearlyFinishedHandler` on token `DATE|PRIMARY|1` emits directive-only `AudioPlayer.Play` (`ENQUEUE`, zero `outputSpeech`/card) with `DATE|PRIMARY|2` and `expectedPreviousToken = DATE|PRIMARY|1`
- [x] `PlaybackNearlyFinishedHandler` on token `DATE|PRIMARY|2` emits `AudioPlayer.Play` (`ENQUEUE`) with `DATE|PRIMARY|3`
- [x] `PlaybackNearlyFinishedHandler` on token `DATE|PRIMARY|3` does **not** enqueue loop 4 (stops cleanly after 3x)

### 2.2 Voice Feedback: Change / Next Song
- [x] `AMAZON.NextIntent` and `ChangeSongIntent` mark `PRIMARY` as `SKIPPED` in DynamoDB
- [x] Immediately emits `AudioPlayer.Play` (`REPLACE_ALL`) for `BACKUP_2` (`BACKUP_DIFFERENT_VIBE`) starting at loop `1`, then `BACKUP_3`, then `AudioPlayer.Stop` when exhausted

### 2.3 Voice Feedback: Save Song
- [x] `SaveSongIntent` resolves active slot (`PRIMARY` / `BACKUP_2` / `BACKUP_3`) from DynamoDB
- [x] Calls `YouTubeFeedbackWriter.likeVideo` AND `addToPlaylist` (lazily instantiating YouTube/Telegram clients only on save)
- [x] Calls `TelegramNotificationSender.sendSavedSong`
- [x] Returns natural spoken confirmation (with `StandardCard`) and logs `SAVED` in DynamoDB
- [x] Resolves missing YouTube video ID via `resolveVideoId` when absent (covered in `MorningDjSkillService` + `YouTubeHttpFeedbackWriterTest`)

### 2.4 Failure, Interaction Model JSON & Safety Fallbacks
- [x] `PlaybackFailedHandler` switches smoothly to `BACKUP_3` with forced preview URL refresh
- [x] `AudioPlayer` state intents (`PauseIntent`, `ResumeIntent`, `StopIntent`, `CancelIntent`) return valid `AudioPlayer.Stop` / `Play` directives
- [x] `en-IN.json`, `en-US.json`, and `skill-manifest.json` parse cleanly and every declared intent routes to a registered ASK handler without error

---

## 3. Infrastructure & End-to-End Verification Checklist (Pre-Live)

- [ ] **AWS Free Tier Audit:** Verify DynamoDB tables use `PROVISIONED` billing mode (<= 25 RCU/WCU total) and CloudWatch Log Groups have `7 days` retention
- [ ] **Manual Recommender Dry Run:** Invoke `recommender-lambda` from AWS Console and verify `MorningDjDailySlate` row created in DynamoDB with 3 valid HTTPS preview URLs
- [ ] **Alexa Developer Simulator Test:**
  - [ ] `"open morning dj"` -> verify speech + audio directive JSON
  - [ ] `"next"` -> verify Backup #2 replaces Primary
  - [ ] `"ask morning dj to save this song"` -> verify track liked on YouTube Music, added to `"Alexa Morning Discography"`, and Telegram message received on phone
- [ ] **Real Echo Hardware Test:** Trigger scheduled Alexa Routine 5 minutes from now and confirm audio loops 2–3x clearly on physical Echo speaker

---

## 4. Edge-Case & Resilience Tests (Standard Patterns)

- [x] **Timezone Boundary (`Clock` Injection):** Running recommender at `02:00 IST` (`20:30 UTC` previous day) keys `MorningDjDailySlate` under the IST calendar date, matching morning Alexa launch (`RecommenderOrchestratorTest` + `SlateDateResolverTest`)
- [x] **Idempotent Save:** Repeating `SaveSongIntent` on an already-saved slot returns spoken confirmation without inserting a duplicate playlist item or sending a second Telegram message (`MorningDjAlexaSkillTest` + `SlotTransitionStateMachineTest`)
- [x] **Repeated Skip / State Machine Exhaustion:** Pressing Next from `PRIMARY -> BACKUP_2 -> BACKUP_3` works smoothly; pressing Next on `BACKUP_3` responds gracefully without crashing (`MorningDjAlexaSkillTest`)
- [ ] **Missing Slate / Cold Start Fallback:** Launching Alexa when today's slate is absent falls back to the latest valid unskipped track or speaks a clear fallback message (core state machine + `findLatestSlate()` verified; add dedicated cold-fallback handler test during Slice 7 if desired)
- [x] **SSML & HTML Escaping:** Song titles containing `&`, `<`, `>`, or quotes (e.g., `"Rock & Roll <Live>"`) neither break Alexa SSML speech nor cause Telegram `400 Bad Request` (`TextEscapersTest` + `AudioDirectiveSupport`)
- [x] **Malformed Token Guard:** Sending a corrupt/null `AudioPlayer` token to `PlaybackNearlyFinishedHandler` recovers cleanly without throwing `NumberFormatException` or `NullPointerException` (`SlotTransitionStateMachineTest`)
- [x] **External API Timeout / `429` Handling:** Simulated HTTP `429` or timeout from iTunes/Last.fm triggers bounded retry / fallback provider cleanly within Lambda timeout (`ResilientHttpClientTest` + `PreviewResolverTest`)

