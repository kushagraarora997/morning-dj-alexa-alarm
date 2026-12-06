# Project To-Do List — Morning DJ (Java 21)

Status Legend: `[ ]` Pending | `[/]` In Progress | `[x]` Done

---

## Phase 0: Workspace & External Account Setup (Manual Prerequisites)
- [x] Define architecture, free-tier guardrails, rules, memory, knowledge base, skills, and test plan
- [x] Add post-conversation file sync rule and create `architecture-diagrams/` (PNG + Mermaid diagrams)
- [x] Add standard-patterns & edge-case prevention rule (`GEMINI.md`, `project-rules.md`, `KNOWLEDGE_BASE.md`, `TESTS.md`)
- [x] Organize multi-module Maven skeleton, Git repo, `docs/`, and `infra/` directory structure
- [x] Configure GitHub remote (`https://github.com/kushagraarora997/morning-dj-alexa-alarm.git`) and push rules, markdown docs, and architecture diagrams
- [x] Add Git hygiene rules (`GEMINI.md`, `project-rules.md`, `project-memory-and-learning` skill): pre-push file audit, commit-time doc sync, and continuous feature/repo updates
- [x] Add no-direct-push-to-`master` branching rule (cut branch from `master`, push branch / merge via PR for easy rollbacks)
- [x] Add automated PR creation, Files Changed audit, Correct-File Verification Gate, PR Review, and `--merge` auto-merge workflow targeting `main`
- [x] Create chronological handoff log (`docs/HISTORY.md`) and enforce type-tailored PR descriptions (`feat`/`fix`/`docs`/`chore`) + detailed PR review comments
- [x] Create unified pre-development specification and mistake-prevention audit (`docs/PROJECT_SPEC.md`)
- [x] Research zero-cost architecture optimizations, standard patterns, tech alternatives, and optional enhancements (`docs/ARCHITECTURE_OPTIONS.md`)
- [x] Verify installed JDK 27 (`C:\Program Files\Java\jdk-27`) compiling `--release 21` via Maven (`mvn clean test`) and create root `AGENT_README.md` handoff guide
- [x] Update Mermaid and PNG architecture diagrams (`docs/architecture-diagrams/`) to match single-table DynamoDB, SnapStart `:live`, ListenBrainz, on-demand preview refresh, and idempotency/failure flows
- [x] Update architecture diagrams (`docs/architecture-diagrams/*.png` & Mermaid `README.md`) to reflect SnapStart `:live`, ListenBrainz, Single-Table DynamoDB, on-demand preview refresh, idempotency, and failure fallbacks
- [ ] Set `C:\Users\kusha\.gemini\antigravity\scratch\morning-dj` as active workspace in Antigravity / VS Code after restart
- [ ] Set system `JAVA_HOME` to `C:\Program Files\Java\jdk-27` (verified compatible with `--release 21` for AWS Lambda `java21`; currently unset so bare `mvn` defaults to JDK 11.0.2)
- [ ] **Google Cloud Console:** Create project, enable **YouTube Data API v3**, configure OAuth 2.0 Desktop/Web credentials, and generate initial refresh token (with `youtube.force-ssl` or `youtube` scope)
- [ ] **YouTube Music:** Create (or let code auto-create) playlist `"Alexa Morning Discography"`
- [ ] **Last.fm:** Create free developer API key for track similarity & real-artist verification
- [ ] **Telegram:** Create bot via `@BotFather`, send `/start`, and capture `BOT_TOKEN` + personal `CHAT_ID`
- [ ] **AWS Account:** Verify Free Tier account, configure **\$1 AWS Budgets billing alert**, verify regional Alexa Skill Lambda compatibility (`us-east-1` / `ap-south-1` / `eu-west-1`)
- [ ] **Amazon Alexa Developer Console:** Create private Custom Skill (`Morning DJ`) with `AudioPlayer` interface enabled

---

## Phase 1: Java 21 Maven Project Scaffolding
- [x] Initialize multi-module Maven project (`pom.xml` + `core` + `recommender-lambda` + `alexa-lambda`)
- [x] Configure lightweight dependencies (`junit-jupiter`, `jackson-databind`, AWS SDK v2 `dynamodb` + `ssm` with `UrlConnectionHttpClient`, `aws-lambda-java-core`/`events`, lean `ask-sdk-core` + `ask-sdk-lambda-support`, and `maven-shade-plugin`)
- [x] Define core domain models, state machine, clock resolver & escapers (`TrackSlot`, `PreviewProvider`, `PreviewReference`, `TrackCandidate`, `FeedbackAction`, `MorningMood`, `SlotState`, `DailySlate`, `PlaybackToken`, `SlateDateResolver`, `PlaybackDecision`, `SlateTransition`, `SlotTransitionStateMachine`, `TextEscapers`)
- [x] Define core port interfaces & shared resilient HTTP client (`SlateRepository`, `TrackHistoryRepository`, `PreviewResolver`, `MusicDiscoveryProvider`, `YouTubeFeedbackWriter`, `NotificationSender`, `ResilientHttpClient`)
- [x] Set up `NotificationSender` interface + `TelegramNotificationSender` implementation using the approved HTML message template (with `sendOperationalAlert`)

---

## Phase 2: Official YouTube Data API v3 Integration
- [x] Implement OAuth 2.0 access-token refresher (`YouTubeOAuthClient`, `YouTubeConfig`, `YouTubeOAuthException` reading env/config and sending Telegram operational alerts on `invalid_grant` / `401` expiry; AWS SSM Parameter loader wiring remaining in Slice 5/6)
- [x] Implement `YouTubeLibraryReader`: fetch `LL` Liked playlist + user YT Music playlists, filter out non-music videos (`categoryId == "10"`), strip video/channel noise via `TrackTextNormalizer`
- [x] Implement `YouTubeHttpFeedbackWriter` (`YouTubeFeedbackWriter`):
  - [x] `likeVideo(videoId)` via `videos.rate`
  - [x] `addToPlaylist(videoId, playlistName)` via `playlistItems.insert` (auto-creating private playlist once if absent)
  - [x] `resolveVideoId(track)` checking pre-resolved/DynamoDB cache first to conserve 100-unit `search.list` quota

---

## Phase 3: Discovery, Anti-AI Filter & Recommendation Engine
- [x] Implement `LastFmDiscoveryClient` (`LastFmConfig`), `RateLimiter`, and `MusicBrainzClient` (`MusicBrainzConfig`, `ReleaseVerifier`) for similar-track discovery, listener enrichment, and <= 1 req/sec release verification
- [x] Implement `PreviewResolver` chain (`ItunesPreviewResolver` primary + `DeezerPreviewResolver` fallback + `ChainedPreviewResolver` with `refreshPreview` and `TrackTextNormalizer`)
- [x] Implement **Anti-AI-Generated Song Filter** (`AntiAiFilter`: word-bounded AI-slop regex, listener threshold, HTTPS preview requirement, and release verification)
- [x] Implement **Wake-Up Scoring & Slate Builder (`RecommenderEngine`, `RecommenderConfig`):**
  - [x] Exclude tracks in cooldown window (`30d`) or previously skipped/disliked via `TrackHistoryRepository`
  - [x] Select **Pick #1** (highest wake-up score balancing mood tags + human listeners)
  - [x] Select **Backup #2** (explicitly from a *different* genre/energy cluster than Pick #1)
  - [x] Select **Backup #3** (safe familiar fallback) + idempotent `generateAndPersistTodaySlate` + YT ID pre-caching

---

## Phase 4: DynamoDB Persistence (Always Free Provisioned Mode) & SSM Config
- [x] Design single-table Provisioned schema (`MorningDj`, `PK = SLATE#yyyy-MM-dd` / `SLATE#LATEST` / `HISTORY`, zero GSIs, zero `Scan` calls)
- [x] Implement `DynamoDbTrackRepository` (`SlateRepository` + `TrackHistoryRepository`), `DynamoDbSlateCodec`, `DynamoTableClient`, and `AwsClientsFactory` (`UrlConnectionHttpClient`) in `core`
- [x] Implement `ParameterStoreReader` and `AwsRuntimeConfigLoader` (Env Var -> AWS SSM Parameter Store precedence)
- [ ] Provision `MorningDj` table in **Provisioned Capacity** mode (`5 RCU / 5 WCU`) inside `infra/template.yaml` (Slice 7)

---

## Phase 5: Private Alexa Skill in Java (`alexa-lambda` & `recommender-lambda`)
- [x] Implement `RecommenderLambdaHandler`, `RecommenderOrchestrator`, and `YouTubeTasteSeedSource`
- [x] Build Alexa Interaction Model JSON (`alexa-lambda/src/main/resources/interaction-model/en-IN.json`, `en-US.json`, and `skill-manifest.json` covering `ChangeSongIntent`, `SaveSongIntent`, `AMAZON.NextIntent`, `AMAZON.PauseIntent`, `AMAZON.ResumeIntent`, `AMAZON.StopIntent`, `AMAZON.CancelIntent`, `AMAZON.HelpIntent`, `AMAZON.PreviousIntent`, `AMAZON.FallbackIntent`)
- [x] Implement `LaunchRequestHandler` (morning greeting + Echo Show `StandardCard` + on-demand Deezer refresh + `AudioPlayer.Play` Pick #1)
- [x] Implement `PlaybackNearlyFinishedHandler` (directive-only loop 30s preview **2x–3x** cleanly using token state)
- [x] Implement `NextOrChangeSongHandler` (mark current track `SKIPPED`, switch to Backup #2 different vibe)
- [x] Implement `SaveSongHandler` (idempotent save -> like + add to YT Music playlist + send Telegram template message + voice confirmation)
- [x] Implement `PlaybackFailedHandler`, `StandardControlHandlers` (`Pause`/`Resume`/`Stop`/`Help`/`Lifecycle`/`SystemException`), & `MorningDjExceptionHandler` (graceful fallback to Backup #3 + error isolation)

---

## Phase 6: Cloud Deployment, Cron & End-to-End Verification
- [ ] Write infrastructure template (AWS SAM `template.yaml` or CloudFormation) enforcing Provisioned DynamoDB + 7-day CloudWatch log retention
- [ ] Deploy `recommender-lambda` + `alexa-lambda` to AWS
- [ ] Configure **EventBridge Scheduler** (e.g., 2:00 AM IST daily) to run `recommender-lambda`
- [ ] Configure **Alexa Scheduled Routine** (wake-up time) -> Custom Action `"open morning dj"`
- [ ] Execute full test checklist in `TESTS.md` (unit tests, dry-run recommendation, Alexa simulator voice flows, real Echo wake-up test)

