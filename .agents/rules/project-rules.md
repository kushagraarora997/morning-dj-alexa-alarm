# Engineering & Workflow Rules

- **Language & Stack:** Java 21 with Maven (multi-module: `core`, `recommender-lambda`, `alexa-lambda`).
- **Planning vs. Coding:** Respect the user's current phase. Do not write production application code while in the planning phase until the user explicitly asks to start coding.
- **Documentation Integrity:** Always update all relevant project files (`docs/TODO.md`, `docs/MEMORY.md`, `docs/KNOWLEDGE_BASE.md`, `docs/MISTAKES.md`, `docs/TESTS.md`, and skills) after every conversation turn so project state never goes stale.
- **No Unverified Claims:** Only state API behaviors, quota numbers, and test results directly observed in docs, code, or command outputs.
- **English Only:** All assistant responses, documentation, commit messages, and code comments must be in English.
- **Standard Patterns & Edge-Case Prevention:**
  - Use clean interfaces (`MusicDiscoveryProvider`, `PreviewResolver`, `TrackRepository`, `NotificationSender`) and immutable Java `record` DTOs instead of ad-hoc maps or tightly coupled client calls.
  - Inject `java.time.Clock` with an explicit user timezone (e.g., `Asia/Kolkata`) everywhere dates are computed—never rely on default JVM/UTC time inside AWS Lambda.
  - Model Alexa playback slots (`PRIMARY`, `BACKUP_2`, `BACKUP_3`) and loop counts (`1..3`) as an explicit state machine with defensive token parsing and fallback defaults.
  - Make cron runs (`DailySlate` generation) and voice actions (`SaveSongIntent`, `NextIntent`) idempotent so duplicate EventBridge/Alexa retries never double-notify, double-insert playlist items, or corrupt state.
  - Enforce explicit HTTP timeouts, bounded exponential backoff on transient `429`/`5xx` errors, HTML/JSON escaping, and null/empty-collection guards on every external integration.

