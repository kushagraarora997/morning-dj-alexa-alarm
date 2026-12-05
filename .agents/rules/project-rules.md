# Engineering & Workflow Rules

- **Language & Stack:** Java 21 with Maven (multi-module: `core`, `recommender-lambda`, `alexa-lambda`).
- **Planning vs. Coding:** Respect the user's current phase. Do not write production application code while in the planning phase until the user explicitly asks to start coding.
- **Documentation Integrity & Handoff History:** Always update all relevant project files (`docs/HISTORY.md`, `docs/TODO.md`, `docs/MEMORY.md`, `docs/KNOWLEDGE_BASE.md`, `docs/MISTAKES.md`, `docs/TESTS.md`, and skills) after every conversation turn and in every commit so any new agent starting cold knows the full project history and decisions.
- **No Unverified Claims:** Only state API behaviors, quota numbers, and test results directly observed in docs, code, or command outputs.
- **English Only:** All assistant responses, documentation, commit messages, and code comments must be in English.
- **Standard Patterns & Edge-Case Prevention:**
  - Use clean interfaces (`MusicDiscoveryProvider`, `PreviewResolver`, `TrackRepository`, `NotificationSender`) and immutable Java `record` DTOs instead of ad-hoc maps or tightly coupled client calls.
  - Inject `java.time.Clock` with an explicit user timezone (e.g., `Asia/Kolkata`) everywhere dates are computed—never rely on default JVM/UTC time inside AWS Lambda.
  - Model Alexa playback slots (`PRIMARY`, `BACKUP_2`, `BACKUP_3`) and loop counts (`1..3`) as an explicit state machine with defensive token parsing and fallback defaults.
  - Make cron runs (`DailySlate` generation) and voice actions (`SaveSongIntent`, `NextIntent`) idempotent so duplicate EventBridge/Alexa retries never double-notify, double-insert playlist items, or corrupt state.
  - Enforce explicit HTTP timeouts, bounded exponential backoff on transient `429`/`5xx` errors, HTML/JSON escaping, and null/empty-collection guards on every external integration.
- **Git Hygiene, Commit-Time Docs & Repo Sync:**
  - Audit `git status` and `git diff --cached --stat` before every commit/push—block secrets, credentials, `target/` build outputs, scratch/temp files, or any incorrect/unrelated file from reaching GitHub, and keep `.gitignore` up to date.
  - Include synchronized updates to `README.md`, `docs/` (`HISTORY.md`, `TODO.md`, `MEMORY.md`, `KNOWLEDGE_BASE.md`, `MISTAKES.md`, `TESTS.md`), and `.agents/` skills/rules in every commit that changes project behavior, architecture, or status.
  - Keep building features incrementally with passing tests (`mvn test`), commit on a dedicated feature/task branch (`feat/...`, `fix/...`, `chore/...`, `docs/...`), and push the branch to `origin` so the GitHub repository stays continuously up to date.
  - **No Direct Push to `main`/`master` & Automated PR Gate:** Never push directly to `main` (GitHub default) or `master`. Always cut a branch from `main`, push that branch, open a PR (`gh pr create`) with a description tailored to the change type (`feat` / `fix` / `docs` / `chore`), run an explicit **Files Changed** inspection, run a **Correct-File Verification Gate** (fixing any wrong/missing files on the branch first), post substantive **PR Review comments** (`gh pr review --comment`), and auto-merge with `--merge --delete-branch` so rollbacks stay atomic.

