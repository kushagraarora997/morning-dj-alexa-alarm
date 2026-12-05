# Project Memory — Morning DJ

Last Updated: 2026-12-05

## 1. User Profile & Preferences
- **Primary Language familiarity:** Java (chose **Java 21** for this project).
- **Assistant communication preference:** Always talk in **English**.
- **Hardware / Hosting:** No always-on home PC or server; wants lightweight, **\$0/month freeware/free-tier cloud** execution.
- **Devices & Accounts:**
  - Has **Amazon Echo / Alexa** and **Amazon Prime** (includes Amazon Music Prime, *not* Unlimited).
  - Listens to music on **YouTube Music** (wants recommendations seeded from YT Music taste).
  - Uses **Telegram** (accepted Telegram Bot API over WhatsApp because Telegram is 100% free with zero template/business fees).
- **Hard Constraints:**
  - **Zero ban risk / 100% Official APIs only** (explicitly rejected scraping/Seal/`yt-dlp` once informed of ban & ToS risks).
  - **No AI-generated songs** allowed in recommendations.
  - **Why iTunes/Deezer + Last.fm/ListenBrainz/MusicBrainz are paired with YouTube:** YouTube Data API v3 provides no raw audio stream URLs (and Alexa has no official YouTube Music skill), and Google removed `relatedToVideoId` + Watch History from the API—so YouTube handles taste reads + saving likes/playlists, Last.fm/ListenBrainz/MusicBrainz handle similarity + anti-AI verification, and iTunes/Deezer supply legal HTTPS 30-second preview streams for Echo.

## 2. Locked-In Product Behavior
1. **Nightly Recommendation Job (Cloud Cron):**
   - Pulls user's YouTube Music likes (`LL` playlist) & music playlists via official **YouTube Data API v3** (`OAuth 2.0`).
   - Discovers & filters real human songs (no AI slop) that have an official HTTPS 30-second preview URL.
   - Picks **Track #1** (Song of the Day), **Backup #2** (explicitly from a *different* genre/energy cluster), and **Backup #3** (safety fallback).
2. **Morning Wake-Up Playback (Alexa Routine -> Private Java Alexa Skill):**
   - Speaks a short morning intro, then plays Track #1's **30-second official preview looped 2–3×** via Alexa `AudioPlayer` (`PlaybackNearlyFinished`).
3. **Voice Feedback Loop on Alexa:**
   - **Skip / Change (`"Alexa, next"` / `"change the song"`):** Logs skip/dislike for Track #1 in DynamoDB and immediately plays **Backup #2** (different type/vibe), looped 2–3×.
   - **Save / Like (`"Alexa, ask Morning DJ to save this song"`):**
     1. Likes the song on YouTube/YT Music (`videos.rate`, `rating=like`).
     2. Adds the song to a dedicated YouTube Music playlist (e.g., `"Alexa Morning Discography"`) via `playlistItems.insert`.
     3. Logs positive feedback in DynamoDB.
     4. Sends the song link & details to the user on **Telegram** using a clean formatted message template.

## 3. Current Phase & Open Decisions
- **Project Working Name:** **Morning DJ** (folder: `C:\Users\kusha\.gemini\antigravity\scratch\morning-dj`; GitHub repo: `https://github.com/kushagraarora997/morning-dj-alexa-alarm.git`).
- **Current Phase:** **Core Slices 1–3 Complete** — Domain/state machine, ports, `ResilientHttpClient`, `TelegramNotificationSender`, `ItunesPreviewResolver`/`DeezerPreviewResolver`/`ChainedPreviewResolver`, `LastFmDiscoveryClient`, rate-limited `MusicBrainzClient`, `AntiAiFilter`, and `TrackTextNormalizer` verified with **53 JUnit 5 tests** (`mvn clean test` passing). Next: Slice 4 (`RecommenderEngine` wake-up scoring + diversity slate builder & YouTube Data API v3 `OAuth`/`LibraryReader`/`FeedbackWriter`).
- **Local Toolchain Verified:** Maven `3.9.16`, Git `2.51.2`, **JDK 27** (`C:\Program Files\Java\jdk-27`, verified `mvn clean test` with `--release 21` -> `BUILD SUCCESS`), plus JDK 25, JDK 20, and default `PATH` JDK `11.0.2` (always set `JAVA_HOME=C:\Program Files\Java\jdk-27` until system `JAVA_HOME` is updated; keep `<maven.compiler.release>21</maven.compiler.release>` for AWS Lambda `java21` SnapStart runtime compatibility).
- **Rules Active:** English-only replies; official APIs only (zero ban risk); no AI-generated songs; AWS Always Free Tier guardrails; **auto-update all project files + `docs/HISTORY.md` after every conversation**; **standard patterns & edge-case prevention** (explicit `Clock`/timezone, idempotency, state machine, defensive API boundaries); **Git hygiene & automated PR workflow** (`main` is the active GitHub default branch; never push directly to `main`/`master`—always cut a branch, audit `git status` + `git diff --cached`, sync docs & `docs/HISTORY.md` on every commit, open a PR via `gh` with a type-tailored description for `feat`/`fix`/`docs`/`chore`, run **Files Changed -> Correct-File Verification -> Detailed PR Review Comments**, fix any incorrect files before merging, and auto-merge with `--merge --delete-branch`).
- **Project Layout & Artifacts:**
  - `pom.xml` (`core`, `recommender-lambda`, `alexa-lambda`), `infra/`, `.gitignore`, `README.md`, `AGENT_README.md`
  - `docs/HISTORY.md` (append-only chronological log of all decisions, commits, PRs, and cold-start agent onboarding)
  - `docs/PROJECT_SPEC.md` (unified pre-development specification, data contracts, risk register, and readiness gates)
  - `docs/ARCHITECTURE_OPTIONS.md` (design patterns blueprint, tech stack comparison, SnapStart/ARM64/single-table DynamoDB/ListenBrainz research, and zero-cost optional enhancements)
  - `docs/architecture-diagrams/01-overall-system-architecture.png` (updated with ARM64/SnapStart `:live`, ListenBrainz, Single-Table DynamoDB + `SLATE#LATEST`, on-demand preview refresh, and Telegram Failure/OAuth alert)
  - `docs/architecture-diagrams/02-voice-feedback-and-loop-flow.png` (updated with `SLATE#LATEST` fallback, directive-only `PlaybackNearlyFinished`, 3-slot state machine, `PlaybackFailed`, and idempotent `SaveSongIntent`)
  - `docs/architecture-diagrams/README.md` (with editable Mermaid diagrams)
- **Pending User Confirmations Before Coding:**
  - Confirm AWS Free Tier account readiness (requires card on file for verification; set \$1 billing alarm).
  - Confirm Telegram Bot creation (`@BotFather`) & target `"Alexa Morning Discography"` playlist name.
  - Confirm exact wake-up time and morning mood preferences (e.g., upbeat vs. chill).

