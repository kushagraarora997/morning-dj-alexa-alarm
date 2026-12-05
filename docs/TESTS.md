# Test Plan & Verification Matrix — Morning DJ

Phase 1 Slices 1 & 2 (`core` domain, state machine, ports, resilient HTTP client, and Telegram Bot API notifier) are verified via `mvn clean test` (42 JUnit 5 tests passing). Remaining items below map to upcoming slices and end-to-end cloud/Echo verification checks.

---

## 1. Unit Tests (`core` module — JUnit 5 + Mockito)

### 1.0 Core Domain, State Machine & Escapers (Slice 1 — JUnit 5)
- [x] `DailySlateTest` (4 tests): rejects matching `genreCluster` between Pick #1 and Backup #2, rejects non-HTTPS preview URLs, preserves `SAVED` feedback when later marked skipped, enforces unmodifiable slot map
- [x] `PlaybackTokenTest` (13 tests): encodes/round-trips `yyyy-MM-dd|SLOT|loopCount`, enforces `loopCount >= 1`, safely recovers null/blank/malformed tokens via `parseOrDefault` without throwing
- [x] `SlateDateResolverTest` (8 tests): resolves `2026-12-04T20:30:00Z` to `2026-12-05` (`02:00 IST`, `WEEKEND_CHILL`) and verifies weekday/weekend mood mapping across all 7 days
- [x] `SlotTransitionStateMachineTest` (7 tests): launch + missing-slate handling, 3x preview loop cap (never loop 4), malformed/null token recovery, stale-date/stale-slot `KeepPlaying` guard, `PRIMARY -> BACKUP_2 -> BACKUP_3 -> stop` exhaustion, `PlaybackFailed -> BACKUP_3` recovery, and idempotent save (`alreadySaved` guard)
- [x] `TextEscapersTest` (2 tests): escapes `&`, `<`, `>`, `"`, `'` safely for Alexa SSML (`&apos;`) and Telegram HTML (`&#39;`), plus null/empty input handling
- [x] `ResilientHttpClientTest` (4 tests): `429` + capped `Retry-After`, exponential backoff on `IOException`, no retry on terminal `4xx`, and `InterruptedException` flag restoration

### 1.1 YouTube Music Filter (`YouTubeLibraryReaderTest`)
- [ ] Filters out non-music liked videos (`categoryId != "10"`, e.g., tech tutorials, vlogs)
- [ ] Keeps music tracks (`categoryId == "10"`) and tracks from explicit YT Music playlists
- [ ] Parses `"Artist - Title"` and `"Title (Official Video)"` cleanly by stripping noise tags (`[Official Audio]`, `(Lyrics)`, `4K`)

### 1.2 Anti-AI-Generated Song Filter (`AntiAiFilterTest`)
- [ ] Rejects candidate missing both iTunes and Deezer catalog matches
- [ ] Rejects candidate with zero/below-threshold Last.fm listeners or AI-slop keywords (`"AI generated"`, `"Suno"`, `"Udio"`)
- [ ] Accepts legitimate human track with verified release metadata + playable HTTPS `previewUrl`

### 1.3 Preview Resolver (`PreviewResolverTest`)
- [ ] Returns HTTPS `previewUrl` from iTunes Search API when matched
- [ ] Falls back to Deezer API when iTunes returns no results or no `previewUrl`
- [ ] Rejects track cleanly when neither provider has a valid HTTPS preview URL

### 1.4 Recommendation Engine & Slate Diversity (`RecommenderEngineTest`)
- [ ] Excludes tracks played within the cooldown window (e.g., last 30 days)
- [ ] Excludes tracks previously marked `SKIPPED` / disliked
- [ ] Guarantees **Backup #2** belongs to a **different genre/vibe cluster** than **Pick #1**
- [ ] Always populates Pick #1, Backup #2, and Backup #3 when >= 3 valid candidates exist

### 1.5 Telegram Notification Template (`TelegramNotificationSenderTest` — 4 tests)
- [x] Escapes special HTML characters (`<`, `>`, `&`, `"`, `'`) in track title/artist/genre/reason so Telegram API never returns `400 Bad Request`
- [x] Formats the full `https://music.youtube.com/watch?v=...` link (plus search-link fallback when video ID absent) and playlist confirmation cleanly
- [x] Handles HTTP non-2xx errors and network `IOException` gracefully without crashing caller or failing Alexa response

---

## 2. Alexa Skill Handler Tests (`alexa-lambda` — JUnit 5)

### 2.1 Wake-Up Launch & 3x Preview Loop
- [ ] `LaunchRequestHandler` loads today's slate from DynamoDB and emits `AudioPlayer.Play` (`REPLACE_ALL`) with token `DATE|PRIMARY|1`
- [ ] `PlaybackNearlyFinishedHandler` on token `DATE|PRIMARY|1` emits `AudioPlayer.Play` (`ENQUEUE`) with `DATE|PRIMARY|2` and `expectedPreviousToken = DATE|PRIMARY|1`
- [ ] `PlaybackNearlyFinishedHandler` on token `DATE|PRIMARY|2` emits `AudioPlayer.Play` (`ENQUEUE`) with `DATE|PRIMARY|3`
- [ ] `PlaybackNearlyFinishedHandler` on token `DATE|PRIMARY|3` does **not** enqueue loop 4 (stops cleanly after 3x)

### 2.2 Voice Feedback: Change / Next Song
- [ ] `AMAZON.NextIntent` and `ChangeSongIntent` mark `PRIMARY` as `SKIPPED` in DynamoDB
- [ ] Immediately emits `AudioPlayer.Play` (`REPLACE_ALL`) for `BACKUP_DIFFERENT_VIBE` starting at loop `1`

### 2.3 Voice Feedback: Save Song
- [ ] `SaveSongIntent` resolves active slot (`PRIMARY` or `BACKUP_DIFFERENT_VIBE`) from DynamoDB
- [ ] Calls `YouTubeFeedbackWriter.likeVideo` AND `addToDiscographyPlaylist`
- [ ] Calls `TelegramNotificationSender.sendSavedSong`
- [ ] Returns natural spoken confirmation and logs `SAVED` in DynamoDB
- [ ] If YouTube video ID wasn't cached yet, triggers `resolveYouTubeVideoId` once and caches it

### 2.4 Failure & Safety Fallbacks
- [ ] `PlaybackFailedHandler` switches smoothly to `BACKUP_FALLBACK` (`Backup #3`)
- [ ] `AudioPlayer` state intents (`PauseIntent`, `StopIntent`, `CancelIntent`) return valid `AudioPlayer.Stop` directives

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

- [ ] **Timezone Boundary (`Clock` Injection):** Running recommender at `02:00 IST` (`20:30 UTC` previous day) keys `MorningDjDailySlate` under the IST calendar date, matching `07:00 IST` Alexa launch
- [ ] **Idempotent Save:** Repeating `SaveSongIntent` on an already-saved slot returns spoken confirmation without inserting a duplicate playlist item or sending a second Telegram message
- [ ] **Repeated Skip / State Machine Exhaustion:** Pressing Next from `PRIMARY -> BACKUP_2 -> BACKUP_3` works smoothly; pressing Next on `BACKUP_3` responds gracefully without crashing
- [ ] **Missing Slate / Cold Start Fallback:** Launching Alexa when today's slate is absent falls back to the latest valid unskipped track or speaks a clear fallback message
- [ ] **SSML & HTML Escaping:** Song titles containing `&`, `<`, `>`, or quotes (e.g., `"Rock & Roll <Live>"`) neither break Alexa SSML speech nor cause Telegram `400 Bad Request`
- [ ] **Malformed Token Guard:** Sending a corrupt/null `AudioPlayer` token to `PlaybackNearlyFinishedHandler` recovers cleanly without throwing `NumberFormatException` or `NullPointerException`
- [ ] **External API Timeout / `429` Handling:** Simulated HTTP `429` or timeout from iTunes/Last.fm triggers bounded retry / fallback provider cleanly within Lambda timeout

