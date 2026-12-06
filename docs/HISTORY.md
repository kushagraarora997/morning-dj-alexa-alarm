# Morning DJ — Chronological Project History & Agent Handoff Log

Purpose: Complete, append-only record of every step, architectural decision, rule update, Pull Request, and commit made in **Morning DJ**. If the user closes Gemini or starts a fresh session with a brand-new agent, reading this file reconstructs the full project timeline and reasoning so nothing is lost or repeated.

---

## 1. Cold-Start Agent Onboarding (Read Order for Any New Session)

Before writing code or making architectural decisions in a new session, read in this order:
1. [GEMINI.md](../GEMINI.md) & [project-rules.md](../.agents/rules/project-rules.md) — always-active constraints, Free Tier limits, Java 21 patterns, and PR/Git rules.
2. [HISTORY.md](HISTORY.md) *(this file)* — exact timeline of what was already decided, built, and merged.
3. [PROJECT_SPEC.md](PROJECT_SPEC.md) — end-to-end functional specification, state machine, quotas, and pre-dev risk register.
4. [ARCHITECTURE_OPTIONS.md](ARCHITECTURE_OPTIONS.md) — approved design patterns, SnapStart/ARM64/Single-Table DynamoDB/ListenBrainz choices, and zero-cost optional enhancements.
5. [MEMORY.md](MEMORY.md), [MISTAKES.md](MISTAKES.md), [KNOWLEDGE_BASE.md](KNOWLEDGE_BASE.md), [TODO.md](TODO.md), and [TESTS.md](TESTS.md).

---

## 2. Current Project State Snapshot

- **GitHub Repository:** `https://github.com/kushagraarora997/morning-dj-alexa-alarm.git`
- **Active Default Branch:** `main` (never commit/push directly to `main` or `master`; always use feature branches + PRs).
- **Development Phase:** **Phase 0 Complete (Planning, Rules, Architecture & Pre-Dev Audit)** — multi-module Maven skeleton (`pom.xml`, `core`, `recommender-lambda`, `alexa-lambda`, `infra/`) exists; **no production Java business classes written yet**.
- **Local Toolchain Note:** `C:\Program Files\Java\jdk-27` (`openjdk version "27"`) is installed and verified with `mvn clean test` compiling to Java 21 bytecode (`<maven.compiler.release>21</maven.compiler.release>` for AWS Lambda `java21`); Windows `JAVA_HOME` is unset by default so bare `mvn` falls back to `JDK 11.0.2` unless `JAVA_HOME` is set. Also see [AGENT_README.md](../AGENT_README.md).

---

## 3. Chronological Timeline of Steps, Decisions & PRs

### 2026-12-05 — Phase 0: Initial Architecture, Skeleton & Repository Bootstrap
- **Commit `41e7ac8`** — *A new project idea to implement for morning alexa dj alarm*
  - Established the core product design: **$0/month, 100% official-API Java 21** morning wake-up system combining **YouTube Music** (taste source + save destination), **Last.fm/MusicBrainz** (discovery + anti-AI filtering), **iTunes/Deezer** (legal 30-second HTTPS previews), **AWS Always Free Tier** (EventBridge + Java 21 Lambdas + Provisioned DynamoDB `<= 25 RCU/WCU` + SSM), **Private Alexa Skill (`AudioPlayer` 2x–3x loop + Skip/Save voice feedback)**, and **Telegram Bot API** notifications.
  - Created Maven multi-module skeleton (`core`, `recommender-lambda`, `alexa-lambda`), `infra/`, `GEMINI.md`, `.agents/rules/project-rules.md`, 4 `.agents/skills/`, `docs/` (`MEMORY.md`, `KNOWLEDGE_BASE.md`, `MISTAKES.md`, `TODO.md`, `TESTS.md`), and PNG + Mermaid diagrams under `docs/architecture-diagrams/`.
- **Commits `bdfadcb`, `44f0241`** — *Configure GitHub origin remote & relative doc links*
  - Pointed `origin` to `https://github.com/kushagraarora997/morning-dj-alexa-alarm.git`, replaced local `file:///` paths in `README.md` and `docs/architecture-diagrams/README.md` with relative links, and pushed initial `main`.
- **Commit `e4b478e`** — *Add Git hygiene, commit-time doc sync, and continuous repo update rules*
  - Added Section 7 in `GEMINI.md` and matching rules in `.agents/rules/project-rules.md` + `project-memory-and-learning` skill requiring pre-push file audits (`git status` + `git diff --cached --stat`), zero secret/artifact leakage, commit-time doc sync, and incremental verified delivery.

### 2026-12-05 — PR #1: Branch-Per-Feature & Atomic Rollback Workflow
- **Branch:** `chore/branch-workflow-rule` (`64f19db`) -> **PR #1** merged into `main` (`21606f8`, `2026-12-05T10:07:32Z`).
- **Why:** User requested never pushing directly to the primary branch—always cutting a branch and integrating via PR so rollbacks remain clean and atomic.
- **Outcome:** Updated `GEMINI.md`, `project-rules.md`, `SKILL.md`, `MEMORY.md`, and `TODO.md`.

### 2026-12-05 — PR #2: Pre-Dev Spec, Architecture Research & YouTube API Rationale
- **Branch:** `docs/project-spec-blueprint` (`500289e`) -> `docs/architecture-research` (`2293bec`, `08f9e9d`) -> **PR #2** merged into `main` (`6c0bd76`, `2026-12-05T10:18:55Z`).
- **Why & Key Decisions Made:**
  1. Created [PROJECT_SPEC.md](PROJECT_SPEC.md) consolidating flows, quotas, state machine, and pre-dev traps (Google OAuth 7-day expiry in `"Testing"` mode, Alexa `PlaybackNearlyFinished` no-speech rule, Alexa 8s timeout mitigation via pre-resolving `youtubeVideoId` at night, UTC vs. IST `Clock` injection, SSML/HTML escaping).
  2. Created [ARCHITECTURE_OPTIONS.md](ARCHITECTURE_OPTIONS.md) after researching zero-cost improvements:
     - **Deezer preview URL expiry trap:** Deezer `dzcdn.net` URLs embed short-lived `hdnea` tokens—store `(previewProvider, providerTrackId)` and refresh dynamically at wake-up time instead of relying on stale 2:00 AM URLs.
     - **Java 21 + ARM64 + SnapStart (`$0` surcharge):** Deploy `ap-south-1` on `arm64` with SAM `AutoPublishAlias: live` (SnapStart does not apply to `$LATEST`).
     - **Single-table DynamoDB (`5 RCU / 5 WCU`) + `SLATE#LATEST` pointer:** Halves table overhead and avoids `Scan`.
     - **ListenBrainz (`api.listenbrainz.org`):** Free, keyless open discovery provider alongside Last.fm + MusicBrainz.
     - **Zero-cost optional enhancements cataloged:** Echo Show/Alexa App `StandardCard`, 1-sentence DJ reason intro, Weekday/Weekend mood profile, `IdentifySongIntent`, `RepeatIntent`, Telegram failure/OAuth-expiry alerts, Sunday Weekly Digest, Google Takeout seed importer.
  3. Clarified & documented **why YouTube alone cannot power Alexa playback or similarity discovery:** YouTube Data API v3 provides metadata only (never audio streams, ToS bans extraction), Echo has no official YT Music skill, and Google removed `search.list(relatedToVideoId=...)` + Watch History from the API.

### 2026-12-05 — PR #3: Automated PR, Files-Changed Gate, Review & Auto-Merge
- **Branch:** `chore/auto-pr-review-merge-workflow` (`440ca43`) -> **PR #3** merged into `main` (`7b82473`, `2026-12-05T10:21:48Z`).
- **Why:** User asked the agent to handle PR creation, review, files-changed verification, correct-file gating, and merging via `gh` CLI (`gh v2.95.0`, logged in as `kushagraarora997`), and aligned the base branch to `main` (the actual GitHub default branch).
- **Outcome:** Executed full 5-step pipeline on PR #3 and codified it in `GEMINI.md`, `project-rules.md`, `SKILL.md`, `MEMORY.md`, `TODO.md`, and `PROJECT_SPEC.md`.

### 2026-12-05 — PR #4: Persistent History Log, Tailored PR Descriptions & Mandatory PR Review Comments
- **Branch:** `docs/history-log-and-pr-review-rules` (`51b5fa7`) -> **PR #4** merged into `main` (`5b20695`, `2026-12-05T10:27:45Z`).
- **Why:** User requested that:
  1. Every PR description/title be tailored specifically to its change type (`feat`, `fix`, `docs`, `chore`, `refactor`, `test`).
  2. Every PR receive substantive **review comments** (`gh pr review --comment`), not bare rubber-stamps.
  3. All steps and decisions be recorded chronologically in `docs/HISTORY.md` so any future session/agent can immediately understand the project's full history and troubleshoot issues if Gemini is closed.

### 2026-12-05 — PR #5: JDK 27 Verification (Java 21 Target) & AI Agent Handoff README
- **Branch:** `docs/agent-handoff-readme` (`4a6ed07`) -> **PR #5** merged into `main` (`bc0752a`, `2026-12-05T10:41:24Z`).
- **Why:** User installed **JDK 27**, confirmed **Java 21** as the feature development/runtime target, and requested a dedicated AI Agent handoff README before restarting VS Code.
- **Decisions & Verification:**
  - Verified `C:\Program Files\Java\jdk-27` (`openjdk version "27"`) compiles/runs `mvn clean test` cleanly across all 4 Maven modules targeting `--release 21` (kept at 21 because AWS Lambda's managed Java LTS runtime + SnapStart supports `java21`).
  - Documented that system `JAVA_HOME` is currently unset (bare `mvn` picks `JDK 11.0.2`), so future sessions should set `JAVA_HOME=C:\Program Files\Java\jdk-27`.
  - Created root [AGENT_README.md](../AGENT_README.md) and synced `README.md`, `docs/MEMORY.md`, `docs/TODO.md`, `docs/PROJECT_SPEC.md`, and `docs/HISTORY.md`.

### 2026-12-05 — PR #6: Architecture Diagrams Sync (Mermaid + PNGs)
- **Branch:** `docs/update-architecture-diagrams` -> merged into `main` (`1c74649`).
- **Why:** Sync visual and Mermaid diagrams with the latest architecture decisions from [PROJECT_SPEC.md](PROJECT_SPEC.md) and [ARCHITECTURE_OPTIONS.md](ARCHITECTURE_OPTIONS.md).
- **What Changed:**
  - Updated [docs/architecture-diagrams/README.md](architecture-diagrams/README.md), [01-overall-system-architecture.png](architecture-diagrams/01-overall-system-architecture.png), and [02-voice-feedback-and-loop-flow.png](architecture-diagrams/02-voice-feedback-and-loop-flow.png) to include **ARM64 + SnapStart (`:live`)**, **ListenBrainz**, **Single-Table DynamoDB (`SLATE#LATEST`)**, **pre-resolved YT video IDs**, **on-demand preview URL refresh (`iTunes lookup` / `Deezer track/{id}`)**, **Telegram Failure / OAuth Expiry Alert**, **directive-only `PlaybackNearlyFinished`**, **3-slot skip state machine**, **`PlaybackFailed` -> Backup #3**, and **idempotent `SaveSongIntent`**.

### 2026-12-05 — PR #7: Core Domain Models, Date Resolver, State Machine & Escapers (Slice 1)
- **Branch / Type:** `feat/core-domain-state-machine` (`feat`) -> merged into `main` (`c4ceb61`).
- **Why / Context:** Implement Phase 1 Slice 1 inside `core` with zero external runtime dependencies, encoding project invariants (`Clock` IST keying, genre diversity between Pick #1 and Backup #2, HTTPS previews, 2x–3x looping, 3-slot skip/failure state machine, idempotent save preparation, and SSML/HTML escaping) structurally in Java 21.
- **Key Decisions & Changes:**
  - Enabled `org.junit.jupiter:junit-jupiter` test dependency in [core/pom.xml](../core/pom.xml) (managed by parent `junit-bom:5.11.4`).
  - Added immutable domain types under `core/src/main/java/com/morningdj/core/domain/`: `TrackSlot`, `PreviewProvider`, `PreviewReference`, `TrackCandidate`, `FeedbackAction`, `MorningMood`, `SlotState`, `DailySlate`, `PlaybackToken`, and `SlateDateResolver`.
  - Added explicit state machine under `core/src/main/java/com/morningdj/core/state/`: sealed `PlaybackDecision` (`PlayTrack`, `EnqueueLoop`, `KeepPlaying`, `StopPlayback`), `SlateTransition`, and `SlotTransitionStateMachine`.
  - Added shared markup character escaper `TextEscapers` (`escapeSsml`, `escapeHtml`) under `core/src/main/java/com/morningdj/core/util/`.
  - Added 33 offline JUnit 5 unit tests (`DailySlateTest`, `PlaybackTokenTest`, `SlateDateResolverTest`, `SlotTransitionStateMachineTest`, `TextEscapersTest`).
- **Verification:** `mvn clean test` with JDK 27 (`--release 21`) passed across all 4 reactor modules (`33` tests run, `0` failures, `0` errors, `0` skipped).

### 2026-12-05 — PR #8: Slice 1 Stale-Token Guard + Slice 2 Ports, Resilient HTTP Client & Telegram Notifier
- **Branch / Type:** `feat/ports-http-client-telegram` (`feat`) -> merged into `main` (`652e5dc`).
- **Why / Context:** Harden Slice 1's `SlotTransitionStateMachine` after code review against out-of-order valid `PlaybackNearlyFinished` callbacks from previously skipped slots/dates, and complete Phase 1 **Slice 2** by defining core architectural ports, a bounded-retry HTTP transport abstraction, and the Telegram Bot API saved-song/alert notifier.
- **Key Decisions & Changes:**
  - **Slice 1 Review Fix:** Updated `SlotTransitionStateMachine.onPlaybackNearlyFinished(DailySlate, String)` so valid parsed tokens from a mismatched date or replaced slot return `KeepPlaying` (ignoring stale callbacks without corrupting the active stream), while malformed/null tokens continue recovering to loop #1 of the active slot.
  - **Build (`pom.xml`, `core/pom.xml`):** Added Jackson BOM (`2.18.2`) and `jackson-databind` to `core` for safe JSON payload construction.
  - **Ports (`com.morningdj.core.port`):** Added `SlateRepository`, `TrackHistoryRepository`, `PreviewResolver`, `MusicDiscoveryProvider`, `YouTubeFeedbackWriter`, and `NotificationSender` (`NotificationResult`).
  - **Resilient HTTP (`com.morningdj.core.http`):** Added testable `HttpTransport` + `JdkHttpTransport` (`java.net.http.HttpClient`), `HttpRequestData`, `HttpResponseData`, `RetryPolicy`, and `ResilientHttpClient` (bounded exponential backoff on `429`/`5xx`/`IOException` honoring capped `Retry-After`, immediate return on non-retryable `4xx`, and proper interrupt flag restoration).
  - **Telegram Notifier (`com.morningdj.core.notify`):** Added `TelegramConfig` and `TelegramNotificationSender` implementing the approved HTML template (escaping `&`, `<`, `>`, `"`, `'` via `TextEscapers.escapeHtml`), search-link fallback when `youtubeVideoId` is absent, operational OAuth/failure alerts, and non-blocking error handling.
  - **Tests & Docs:** Added 9 new JUnit 5 tests (`ResilientHttpClientTest`, `TelegramNotificationSenderTest`, and stale-token regression test in `SlotTransitionStateMachineTest`) and updated `docs/TODO.md`, `docs/TESTS.md`, `docs/MEMORY.md`, and `docs/HISTORY.md`.
- **Verification:** `mvn clean test` with JDK 27 (`--release 21`) passed across all 4 reactor modules (`42` tests run, `0` failures, `0` errors, `0` skipped).

### 2026-12-05 — PR #9: Preview Resolvers (iTunes/Deezer), Discovery (Last.fm/MusicBrainz), Anti-AI Filter & Normalizer (Slice 3)
- **Branch / Type:** `feat/preview-discovery-anti-ai` (`feat`) -> merged into `main` (`3e84fd3`).
- **Why / Context:** Implement **Slice 3** inside `core`: official 30-second HTTPS preview resolution with on-demand ID refresh, similar-track discovery with strict human/release verification, and shared title normalization.
- **Key Decisions & Changes:**
  - **Normalization (`com.morningdj.core.util.TrackTextNormalizer`):** Shared regex noise stripping (`[Official Audio]`, `(Lyrics)`, `4K`, `- Topic`), `"Artist - Title"` parsing, karaoke/tribute filtering, exact-match catalog scoring, and strict HTTPS URI parsing.
  - **Preview Resolution (`com.morningdj.core.preview`):** Added shared `PreviewHttpSupport` (candidate selection helper + non-throwing JSON GET), `ItunesPreviewResolver` (search + `/lookup?id=` refresh), `DeezerPreviewResolver` (search + `/track/{id}` refresh for expiring `dzcdn.net` signed URLs), and `ChainedPreviewResolver` (`iTunes -> Deezer`).
  - **Discovery & Verification (`com.morningdj.core.discovery`):** Added deterministic `RateLimiter` (`Clock` + `Sleeper`), `LastFmConfig`/`LastFmDiscoveryClient` (`track.getSimilar`, `artist.getTopTracks` fallback, `track.getInfo`), `ReleaseVerifier`, `MusicBrainzConfig`/`MusicBrainzClient` (`<= 1 req/sec` with descriptive `User-Agent`), and `AntiAiFilter` (word-bounded AI-slop regex preventing false positives on `"Studio"`, listener threshold, HTTPS preview check, and release verification).
  - **Tests & Docs:** Added 11 offline JUnit 5 tests (`TrackTextNormalizerTest`, `PreviewResolverTest`, `DiscoveryClientsTest`, `AntiAiFilterTest`) and updated `docs/TODO.md`, `docs/TESTS.md`, `docs/MEMORY.md`, and `docs/HISTORY.md`.
- **Verification:** `mvn clean test` with JDK 27 (`--release 21`) passed across all 4 reactor modules (`53` tests run, `0` failures, `0` errors, `0` skipped).

### 2026-12-05 — PR #10: Deep Code Audit of Slices 1–3 + Mistakes/Memory/Knowledge Base Sync
- **Branch / Type:** `fix/review-slices-1-to-3-and-docs-sync` (`fix`) -> merged into `main` (`cd96aa8`).
- **Why / Context:** Perform a full line-by-line review of Slices 1–3, harden subtle boundary bugs, log all implementation mistakes & engineering learnings permanently, record exact test results, and sync `KNOWLEDGE_BASE.md` + `AGENT_README.md`.
- **Key Decisions & Changes:**
  - **Canonical Key Unification (`TrackCandidate`):** Delegated `TrackCandidate.normalizeKey` to `TrackTextNormalizer.normalizeForComparison` (with safe fallback) so noisy YouTube titles and Last.fm tracks always share identical deduplication keys.
  - **HTTP & Sleep Hardening (`HttpRequestData`, `JdkHttpTransport`, `RetryPolicy`, `RateLimiter`):** Sanitized null/blank header keys and null values on requests, joined multi-value response headers with `", "`, and switched production sleepers to Java 21 `Thread.sleep(Duration)`.
  - **Discovery Robustness (`MusicBrainzClient`, `LastFmDiscoveryClient`):** Sanitized backslashes alongside quotes in MusicBrainz Lucene queries and preserved inline Last.fm listener/playcount stats if `track.getInfo` fails.
  - **Docs & Learnings Synced:** Logged mistakes #12–#16 in [docs/MISTAKES.md](MISTAKES.md), recorded full 56-test breakdown + coding discipline learnings in [docs/MEMORY.md](MEMORY.md), updated [docs/KNOWLEDGE_BASE.md](KNOWLEDGE_BASE.md) & [docs/TESTS.md](TESTS.md), and synced [AGENT_README.md](../AGENT_README.md) from Phase 0 to Slices 1–3 Complete.
- **Verification:** `mvn clean test` with JDK 27 (`--release 21`) passed across all 4 reactor modules (`56` tests run, `0` failures, `0` errors, `0` skipped).

### 2026-12-05 — PR #11: Recommender Engine & Official YouTube Data API v3 Integration (Slice 4)
- **Branch / Type:** `feat/recommender-and-youtube` (`feat`) -> merged into `main` (`a3681af`).
- **Why / Context:** Complete Phase 2 + Phase 3 scoring engine inside `core`, connecting official YouTube Music library taste reads and voice-save writes with cooldown-aware, diverse 3-slot daily slate curation.
- **Key Decisions & Changes:**
  - **HTTP Helpers (`HttpRequestData`):** Added `postForm` and authorized `postJson` convenience factories.
  - **Recommender Engine (`com.morningdj.core.recommender`):** Added `RecommenderConfig`, `InsufficientCandidatesException`, and `RecommenderEngine` (30-day cooldown + skipped-track exclusion via `TrackHistoryRepository`, weekday upbeat vs. weekend chill scoring, strict Pick #1 vs. Backup #2 genre separation, familiar seed fallback for Backup #3, cached/pre-resolved `youtubeVideoId`, and idempotent `generateAndPersistTodaySlate`).
  - **Official YouTube Data API v3 (`com.morningdj.core.youtube`):** Added `YouTubeConfig`, `YouTubeOAuthException`, `YouTubeOAuthClient` (instance-scoped synchronized Bearer token cache + `invalid_grant` Telegram operational alert), `YouTubeApiSupport` (automatic `401` token refresh retry), `YouTubeLibraryReader` (`LL` filtered strictly to `categoryId == "10"` via batched `videos.list` + explicit user playlists), and `YouTubeHttpFeedbackWriter` (cache-first `resolveVideoId`, `videos.rate`, and `playlistItems.insert` with one-time private playlist auto-creation).
  - **Tests & Docs:** Added 6 offline JUnit 5 tests (`RecommenderEngineTest`, `YouTubeOAuthClientTest`, `YouTubeLibraryReaderTest`, `YouTubeHttpFeedbackWriterTest`) and synced `docs/TODO.md`, `docs/TESTS.md`, `docs/MEMORY.md`, `docs/KNOWLEDGE_BASE.md`, `AGENT_README.md`, and `docs/HISTORY.md`.
- **Verification:** `mvn clean test` with JDK 27 (`--release 21`) passed across all 4 reactor modules (`62` tests run, `0` failures, `0` errors, `0` skipped).

### 2026-12-05 — PR #12: Single-Table Provisioned DynamoDB Repository & AWS SSM Config Loader (Slice 5)
- **Branch / Type:** `feat/dynamodb-and-aws-config` (`feat`) -> merged into `main` (`3422f7a`).
- **Why / Context:** Implement Phase 4 persistence and runtime configuration loading in `core`, staying strictly within AWS Always Free Tier (`UrlConnectionHttpClient`, single Provisioned table design, zero full-table `Scan` operations).
- **Key Decisions & Changes:**
  - **AWS SDK v2 (`pom.xml`, `core/pom.xml`):** Added AWS SDK v2 BOM (`2.29.52`) plus `dynamodb`, `ssm`, and `url-connection-client` while excluding `netty-nio-client` and `apache-client` for fast Lambda SnapStart cold starts.
  - **Single-Table DynamoDB (`com.morningdj.core.aws`):** Added `DynamoTableClient`, `AwsClientsFactory`, `DynamoDbSlateCodec`, and `DynamoDbTrackRepository` (`PK = SLATE#<date>`, `PK = SLATE#LATEST`, `PK = HISTORY` / `SK = <trackKey>`, atomic idempotent `saveIfAbsent` via `attribute_not_exists(PK)`, condition-guarded `SLATE#LATEST` pointer preventing historical writes from regressing newer dates, paginated `Query` on `PK=HISTORY`, and atomic `ADD` feedback counters).
  - **SSM Config Loader (`ParameterStoreReader`, `AwsRuntimeConfigLoader`):** Added Env Var -> AWS SSM Parameter Store precedence for DynamoDB table name, Telegram, Last.fm, and YouTube OAuth credentials.
  - **Tests & Docs:** Added 6 offline JUnit 5 tests (`DynamoDbTrackRepositoryTest`, `AwsRuntimeConfigLoaderTest`) and synced `docs/TODO.md`, `docs/TESTS.md`, `docs/MEMORY.md`, `docs/KNOWLEDGE_BASE.md`, `AGENT_README.md`, and `docs/HISTORY.md`.
- **Verification:** `mvn clean test` with JDK 27 (`--release 21`) passed across all 4 reactor modules (`68` tests run, `0` failures, `0` errors, `0` skipped).

### 2026-12-05 — PR #13: Cross-Slice Exception Handling & Structured Diagnostic Logging Hardening
- **Branch / Type:** `fix/exception-handling-and-structured-logging` (`fix`) -> merged into `main` (`9f4f8ba`).
- **Why / Context:** Audit all Slices 1–5 exception boundaries and logging statements so CloudWatch troubleshooting is fast, consistent, and guaranteed never to leak OAuth/bot/API secrets.
- **Key Decisions & Changes:**
  - **Shared Secret-Safe Log Utility (`LogDiagnostics`):** Strips query strings (`?api_key=...`), redacts Telegram `/bot<token>/` path segments, flattens multiline messages for single-line CloudWatch Logs, and formats null-message exceptions safely.
  - **Typed Diagnostic Exceptions (`YouTubeApiException`, `DynamoDbRepositoryException`):** Captures HTTP status + endpoint path + Google error `reason` (e.g., `quotaExceeded`) on YouTube API errors, and captures `operation`, `tableName`, and `partitionKey` on DynamoDB SDK failures.
  - **Uniform `[MDJ-*]` Structured Logging Across `core`:** Added searchable diagnostic log codes across `ResilientHttpClient` (`[MDJ-HTTP-*]`), `TelegramNotificationSender` (`[MDJ-TG-*]`), `PreviewHttpSupport` (`[MDJ-PREVIEW-*]`), `LastFmDiscoveryClient` (`[MDJ-LASTFM-*]`), `MusicBrainzClient` (`[MDJ-MB-*]`), `SlotTransitionStateMachine` (`[MDJ-TOKEN-*]`), `RecommenderEngine` (`[MDJ-REC-*]`), `YouTubeOAuthClient`/`YouTubeApiSupport` (`[MDJ-YT-*]`), `DynamoDbTrackRepository`/`DynamoDbSlateCodec` (`[MDJ-DDB-*]`), and `ParameterStoreReader` (`[MDJ-SSM-*]`).
  - **Tests & Docs:** Added `LogDiagnosticsTest` (2), `YouTubeApiException` test in `YouTubeHttpFeedbackWriterTest` (+1), and `DynamoDbRepositoryException` test in `DynamoDbTrackRepositoryTest` (+1); synced `docs/TESTS.md`, `docs/MEMORY.md`, `docs/KNOWLEDGE_BASE.md`, `AGENT_README.md`, and `docs/HISTORY.md`.
- **Verification:** `mvn clean test` with JDK 27 (`--release 21`) passed across all 4 reactor modules (`72` tests run, `0` failures, `0` errors, `0` skipped).

### 2026-12-07 — PR #14: Nightly Recommender Lambda, Alexa Skill AudioPlayer Handlers & Interaction Model JSON (Slice 6)
- **Branch / Type:** `feat/lambda-handlers-and-alexa-skill` (`feat`) -> targeting `main`.
- **Why / Context:** Implement both deployable AWS Lambda handlers (`recommender-lambda` and `alexa-lambda`) plus the Alexa Custom Skill interaction model JSONs (`en-IN.json`, `en-US.json`, `skill-manifest.json`), wired cleanly to `core` with lean shaded uber-JARs and SnapStart-safe lazy client initialization.
- **Key Decisions & Changes:**
  - **Maven Dependencies & Shaded Packaging (`pom.xml`, `recommender-lambda/pom.xml`, `alexa-lambda/pom.xml`):** Added `aws-lambda-java-core:1.4.1`, `aws-lambda-java-events:3.16.1`, lean `ask-sdk-core:2.86.0` + `ask-sdk-lambda-support:2.86.0` (omitting umbrella `ask-sdk` servlet/AWS-v1/Apache bloat via `CustomSkillBuilder`), and `maven-shade-plugin:3.6.0` producing `16.3 MB` & `17.7 MB` Lambda artifacts.
  - **Nightly Recommender (`com.morningdj.recommender`):** Added `TasteSeedSource`, `YouTubeTasteSeedSource` (bounded YouTube taste hydration into playable `TrackCandidate` seeds), `RecommenderOrchestrator` (idempotent daily curation + Telegram operational alerting on non-OAuth failures), and `RecommenderLambdaHandler` (`LazyAwsClients` static holder preventing offline `<clinit>` failures).
  - **Alexa Skill (`com.morningdj.alexa` & `alexa-lambda/src/main/resources/interaction-model/`):** Added `en-IN.json`, `en-US.json`, and `skill-manifest.json` (`morning dj`, `ChangeSongIntent`, `SaveSongIntent`, required `AudioPlayer` built-in intents); implemented `MorningDjSkillService` (lazy `SaveClients`, on-demand Deezer preview refresh, idempotent save persistence), `AudioDirectiveSupport` (`StandardCard` + `AudioItemMetadata` + SSML escaping + strict directive-only `ENQUEUE`), `LaunchRequestHandler`, `PlaybackNearlyFinishedHandler`, `NextOrChangeSongHandler`, `SaveSongHandler`, `PlaybackFailedHandler`, `StandardControlHandlers`, `MorningDjExceptionHandler`, and `MorningDjStreamHandler`.
  - **Tests & Docs:** Added `RecommenderOrchestratorTest` (3), `YouTubeTasteSeedSourceTest` (1), and `MorningDjAlexaSkillTest` (6, including end-to-end ASK JSON round-trips and interaction-model intent validation); logged Mistake #17 in `docs/MISTAKES.md` and synced `docs/TODO.md`, `docs/TESTS.md`, `docs/MEMORY.md`, `docs/KNOWLEDGE_BASE.md`, `AGENT_README.md`, and `docs/HISTORY.md`.
- **Verification:** `mvn clean package` with JDK 27 (`--release 21`) passed across all 4 reactor modules (**82 tests run**: `72` `core` + `4` `recommender-lambda` + `6` `alexa-lambda`, `0` failures, `0` errors, `0` skipped; `BUILD SUCCESS` in `31.233 s`).

---

## 4. Entry Template for Future PRs & Milestones

Append a concise entry here before committing/merging any new branch:

```markdown
### YYYY-MM-DD — PR #<N>: <Short Title>
- **Branch / Type:** `<branch-name>` (`feat` / `fix` / `docs` / `chore`) -> merged into `main` (`<merge-commit-sha>`).
- **Why / Context:** <Problem solved or feature added>
- **Key Decisions & Changes:** <Files/modules/behaviors changed and important trade-offs>
- **Verification:** <Tests/commands observed passing (e.g., `mvn test`, `gh pr diff`, Simulator)>
```
