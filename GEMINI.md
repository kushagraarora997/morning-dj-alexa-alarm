# Morning DJ — Project Rules (Always Active)

These rules govern all work in this workspace.

## 1. Communication Rule
- **Always respond in English.** Even if the user writes in Hinglish, Hindi, or any other language, reply strictly in clear, concise English.

## 2. Official APIs & Zero Ban Risk
- **Official APIs only.** Never use `yt-dlp`, Seal, browser cookie scraping, or unofficial private endpoints against YouTube, Amazon Music, or any other platform.
- Never store or commit OAuth tokens, client secrets, Telegram bot tokens, or AWS credentials in source files or git. Use environment variables / AWS SSM Parameter Store / Secrets Manager.

## 3. Music & Recommendation Constraints
- **No AI-generated songs.** Every recommended track must pass real-artist/release verification (e.g., iTunes Search API + Last.fm / MusicBrainz signals).
- Every picked song (primary and backups) must have a verified playable official HTTPS 30-second preview URL before selection.
- Backup #2 must come from a different genre/vibe cluster than Pick #1 so "change the song" gives a genuinely different mood.

## 4. AWS Free Tier Guardrails
- Keep all AWS resources inside the **AWS Always Free Tier** (`Java 21` on AWS Lambda, EventBridge Scheduler, DynamoDB in **Provisioned Capacity** mode capped at <= 25 RCU / 25 WCU total, CloudWatch Logs retention set to 7 days).
- Never provision DynamoDB in On-Demand mode for this personal project unless explicitly approved.

## 5. Memory, Mistakes & Testing Discipline
- **Post-Conversation File Sync Rule:** After every conversation/turn with the user, update all relevant project files (`docs/HISTORY.md`, `docs/MEMORY.md`, `docs/TODO.md`, `docs/KNOWLEDGE_BASE.md`, `docs/MISTAKES.md`, `docs/TESTS.md`, rules, and skills) to reflect any new decisions, requirements, progress, or learnings before ending the turn.
- Before major changes or coding sessions, read `docs/HISTORY.md`, `docs/PROJECT_SPEC.md`, `docs/MEMORY.md`, `docs/MISTAKES.md`, `docs/KNOWLEDGE_BASE.md`, and `docs/TODO.md`.
- Whenever an error, wrong assumption, API surprise, or failed command occurs, log the root cause and prevention rule in `docs/MISTAKES.md` immediately so it is never repeated.
- Whenever a new pattern, API quirk, or architecture lesson is learned, update `docs/KNOWLEDGE_BASE.md` or create/update a skill under `.agents/skills/`.
- Every behavior change must be covered by unit/integration tests defined in `docs/TESTS.md`.

## 6. Standard Patterns & Edge-Case Prevention
- **Standard Patterns Only:** Always build using proven, idiomatic Java 21 and cloud design patterns (Strategy/Provider interfaces, Repository pattern, explicit State Machine for Alexa playback/loops, Dependency Injection with `Clock`, Idempotency keys, and bounded Retries/Timeouts) so edge cases are prevented structurally rather than patched ad-hoc.
- **Fail-Safe Defaults:** Every external API call (YouTube, Last.fm, MusicBrainz, iTunes/Deezer, Telegram, DynamoDB) must handle nulls, empty results, rate limits, timeouts, and duplicate invocations gracefully without breaking wake-up playback.

## 7. Git Hygiene, Commit-Time Docs & Continuous Repo Sync
- **Pre-Commit & Pre-Push File Guardrail:** Before every `git commit` or `git push`, inspect `git status` and `git diff --cached --stat` (plus a secrets scan) to verify that **only intentional, verified project files** are staged. Never commit or push secrets, `.env` files, OAuth/client JSONs, tokens, build artifacts (`target/`, `*.jar`), temporary/scratch files, OS/IDE junk, or unrelated/broken files; update `.gitignore` immediately if any unwanted file shows up.
- **Commit-Time Documentation Sync:** Never make a commit without updating all affected documentation (`README.md`, `docs/HISTORY.md`, `docs/TODO.md`, `docs/MEMORY.md`, `docs/KNOWLEDGE_BASE.md`, `docs/MISTAKES.md`, `docs/TESTS.md`, and relevant `.agents/rules/` or `.agents/skills/`) so the repo docs and chronological handoff history always match the code and architecture.
- **Continuous Feature Delivery & Repo Updates:** During active implementation, keep adding features incrementally in small, test-verified slices (run `mvn test` / verification checks before committing), commit cleanly, and push your feature branch to `origin` so GitHub stays current.
- **Branch-Per-Feature & No Direct Push to `main`/`master`:** Never commit or push new changes directly to `main` (GitHub default) or `master`. Always cut a descriptive branch from `main` (e.g., `feat/<topic>`, `fix/<topic>`, `docs/<topic>`, `chore/<topic>`), push the branch to `origin/<branch>`, and integrate via Pull Request (`--merge`) so every change can be rolled back cleanly as a single unit.
- **Automated PR, Files-Changed, Correct-File Gate & Self-Review Workflow:** When shipping any branch via GitHub CLI (`gh`):
  1. **Create Tailored PR:** Open a PR targeting `main` (`gh pr create`) with a clear title and structured description tailored to the change type (`feat`, `fix`, `docs`, `chore`, `refactor`, `test`)—covering **Why/Context**, **What Changed**, **Verification/Tests**, and **Rollback/Risk Notes**.
  2. **Files Changed Step:** Inspect `gh pr diff <pr> --name-only` and `git diff origin/main...HEAD --stat` to list every modified/added/deleted file.
  3. **Correct-File Verification Gate:** Explicitly check every changed file against task scope—confirm zero secrets, `.env` files, tokens, `target/`, `*.jar`, temp/scratch files, or wrong/unrelated files, and confirm `docs/HISTORY.md` + affected docs are synced. **If any file is incorrect or incomplete, fix it on the branch, push the fix commit, and re-verify before merging.**
  4. **Mandatory PR Review Comments Step:** Always post a substantive, technical review comment on the PR (`gh pr review <pr> --comment --body ...`) assessing correctness, design patterns, edge cases, test coverage, documentation/history sync, and the Correct-File Gate verdict.
  5. **Auto-Merge:** Once all checks and the Correct-File Gate pass, merge with an atomic merge commit and delete the branch (`gh pr merge <pr> --merge --delete-branch`), then sync local `main`.

