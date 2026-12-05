# AI Agent Handoff README — Morning DJ

> **Read this file FIRST** whenever starting a new AI Agent / Antigravity / VS Code session on **Morning DJ**. It tells you exactly where the previous session left off, how the local toolchain is configured, what rules cannot be violated, and what to do next.

---

## 1. Where the Last AI Agent Session Left Off

- **Repository:** `https://github.com/kushagraarora997/morning-dj-alexa-alarm.git`
- **Local Workspace Root:** `C:\Users\kusha\.gemini\antigravity\scratch\morning-dj` *(make sure VS Code / Antigravity opens this folder as the active workspace, not a subfolder like `.agents\rules`)*.
- **Active Default Branch:** `main` (PRs #1–#10 merged cleanly; see [docs/HISTORY.md](docs/HISTORY.md) for full details).
- **Current Phase:** **Core Slices 1–3 Complete & Reviewed (`56` JUnit 5 tests passing via `mvn clean test`)**
  - Multi-module Maven layout (`pom.xml`, `core`, `recommender-lambda`, `alexa-lambda`, `infra/`).
  - Implemented `com.morningdj.core.{domain,state,port,http,notify,preview,discovery,util}` (pure domain/state machine, core ports, bounded-retry `ResilientHttpClient`, `TelegramNotificationSender`, `ItunesPreviewResolver`/`DeezerPreviewResolver`/`ChainedPreviewResolver`, `LastFmDiscoveryClient`, `MusicBrainzClient`, `AntiAiFilter`, `TrackTextNormalizer`).
  - Remaining slices: `RecommenderEngine`, official YouTube Data API v3 clients, Provisioned DynamoDB repository, `recommender-lambda` & `alexa-lambda` handlers, and AWS SAM `infra/template.yaml`.
- **Java Toolchain Decision (Verified):**
  - **Local JDK:** **JDK 27** (`C:\Program Files\Java\jdk-27`, `openjdk version "27"`) is installed alongside JDK 25 (`C:\Program Files\Eclipse Adoptium\jdk-25.0.2.10-hotspot`), JDK 20, and default JDK 11.0.2.
  - **Target Runtime / Bytecode:** Keep **`<maven.compiler.release>21</maven.compiler.release>`** in [pom.xml](pom.xml) so compiled artifacts run natively on **AWS Lambda `java21` (ARM64 + SnapStart)**.
  - **Important Shell Note:** Windows `JAVA_HOME` is unset by default, so bare `mvn` currently picks up JDK 11.0.2. Until `JAVA_HOME` is updated globally, run Maven in PowerShell with:
    ```powershell
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-27'
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
    mvn clean test
    ```

---

## 2. Mandatory Cold-Start Reading Order

Before planning or editing any code, read these files in order:
1. [GEMINI.md](GEMINI.md) & [.agents/rules/project-rules.md](.agents/rules/project-rules.md) — Always-active rules, AWS Free Tier limits, Java 21 patterns, and Git/PR gates.
2. [docs/HISTORY.md](docs/HISTORY.md) — Chronological log of all past commits, PRs (#1–#4+), and why every decision was made.
3. [docs/PROJECT_SPEC.md](docs/PROJECT_SPEC.md) — End-to-end product spec, Alexa state machine, external API contracts, and pre-dev risk register.
4. [docs/ARCHITECTURE_OPTIONS.md](docs/ARCHITECTURE_OPTIONS.md) — Approved patterns (`record`s, `Clock`, Strategy, Chain of Responsibility, State Machine, Ports & Adapters) and zero-cost enhancements.
5. [docs/MEMORY.md](docs/MEMORY.md), [docs/MISTAKES.md](docs/MISTAKES.md), [docs/KNOWLEDGE_BASE.md](docs/KNOWLEDGE_BASE.md), [docs/TODO.md](docs/TODO.md), and [docs/TESTS.md](docs/TESTS.md).

---

## 3. Non-Negotiable Project Rules

1. **Always respond in English** (even if the user writes in Hinglish or Hindi).
2. **100% Official APIs Only (Zero Ban Risk):** Never use `yt-dlp`, Seal, browser cookie scraping, or unofficial endpoints.
   - **YouTube Data API v3** reads taste (`LL` filtered by `categoryId == "10"` + playlists) and writes saves (`videos.rate` + `playlistItems.insert`).
   - **Last.fm + ListenBrainz + MusicBrainz** handle similarity discovery and anti-AI verification (because YouTube removed `relatedToVideoId` and `Watch History`).
   - **iTunes Search API / Deezer Public API** provide legal 30-second HTTPS previews for Echo `AudioPlayer` (because Echo has no YT Music skill and YouTube provides no raw audio URLs). **Store `(previewProvider, providerTrackId)` and refresh expiring Deezer `hdnea` URLs on demand.**
   - **Telegram Bot API** sends free saved-song notifications and failure/OAuth-expiry alerts.
3. **Zero AI-Generated Songs:** Every candidate must pass real-artist/release + listener thresholds + HTTPS preview verification.
4. **AWS Always Free Tier Guardrails:**
   - **DynamoDB:** Must use **`PROVISIONED`** billing mode (`<= 25 RCU / 25 WCU` total — recommended single-table `MorningDj` at `5 RCU / 5 WCU` with a `SLATE#LATEST` pointer item). **Never On-Demand.**
   - **Lambda:** `java21` + `arm64` + **SnapStart** (`AutoPublishAlias: live`, never `$LATEST`) in `ap-south-1` (Mumbai), lean dependencies (no Spring Boot).
   - **CloudWatch Logs:** 7-day retention.
   - **Secrets:** Never commit tokens, `.env`, or OAuth JSONs; use env vars / AWS SSM Parameter Store.
5. **Post-Conversation & Commit-Time Doc Sync:** Update [docs/HISTORY.md](docs/HISTORY.md), [docs/MEMORY.md](docs/MEMORY.md), [docs/TODO.md](docs/TODO.md), [docs/MISTAKES.md](docs/MISTAKES.md), [docs/KNOWLEDGE_BASE.md](docs/KNOWLEDGE_BASE.md), and [docs/TESTS.md](docs/TESTS.md) whenever decisions, progress, or code change.

---

## 4. Required Git, PR & Review Workflow (No Direct Push to `main`)

GitHub CLI (`gh` v2.95.0) is installed and authenticated as `kushagraarora997`. Follow this exact 6-step workflow for **every** task:
1. **Cut a Branch:** Never commit or push directly to `main` or `master`. Cut a branch from latest `main` (`feat/<topic>`, `fix/<topic>`, `docs/<topic>`, `chore/<topic>`).
2. **Implement & Verify:** Run `mvn test` (with `JAVA_HOME=C:\Program Files\Java\jdk-27` targeting Java 21) and sync `docs/HISTORY.md` + affected docs.
3. **Stage & Audit:** Inspect `git status` and `git diff --cached --stat` (no secrets, `target/`, `*.jar`, or scratch files), commit, and push `origin/<branch>`.
4. **Create Tailored PR:** `gh pr create --base main` with title and body tailored to the change type (`feat`, `fix`, `docs`, `chore`) covering **Why/Context**, **What Changed**, **Verification**, and **Rollback Notes**.
5. **Files Changed + Correct-File Gate + Mandatory Review Comments:** Inspect `gh pr diff <pr> --name-only` and full diff to verify every changed file is right (fix on branch first if anything is wrong), then post a substantive technical review via `gh pr review <pr> --comment --body ...`.
6. **Auto-Merge & Sync:** Merge via `gh pr merge <pr> --merge --delete-branch`, then fast-forward local `main`.

---

## 5. Immediate Next Steps for the Next Session

1. **Confirm Pending User Prerequisites (from [docs/TODO.md](docs/TODO.md) & [docs/PROJECT_SPEC.md](docs/PROJECT_SPEC.md)):**
   - Morning wake-up time, mood preference (e.g., upbeat weekdays vs. chill weekends), preview loop count (`2x` vs `3x`), and playlist name (`"Alexa Morning Discography"`).
   - Readiness of external accounts/keys (Google Cloud YouTube OAuth App set to `"In Production"` personal mode, Last.fm API key, Telegram `@BotFather` bot + `chat_id`, AWS Free Tier + `$1` budget alert, Alexa Developer Console Private Skill).
2. **Continue Incremental Feature Slices (Next Up = Slice 4):**
   - **Done (`#7`–`#10`):** Slices 1–3 in `core` (domain, state machine, ports, `ResilientHttpClient`, Telegram notifier, iTunes/Deezer preview chain, Last.fm/MusicBrainz discovery, `AntiAiFilter`, `TrackTextNormalizer`) — **56 tests passing**.
   - **Slice 4 (`feat/recommender-and-youtube`):** `RecommenderEngine` wake-up scoring + diversity slate builder, Google OAuth 2.0 refresher, `YouTubeLibraryReader` (`categoryId == "10"` + playlists), and `YouTubeFeedbackWriter` (`videos.rate`, `playlistItems.insert`, `search.list` caching).
   - **Slice 5 (`feat/dynamodb-repository`):** Single-table Provisioned `DynamoDbTrackRepository` (`SLATE#LATEST`, idempotent `markSaved`, AWS SDK v2 `UrlConnectionHttpClient`).
   - **Slice 6 (`feat/lambda-handlers-and-alexa-skill`):** `recommender-lambda` + `alexa-lambda` ASK SDK v2 handlers & interaction model JSON.
   - **Slice 7 (`feat/infra-sam-template`):** AWS SAM `template.yaml` (`ARM64`, SnapStart `:live`, Provisioned DynamoDB, EventBridge cron, 7-day logs).
