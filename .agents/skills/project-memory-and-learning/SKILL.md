---
name: project-memory-and-learning
description: >-
  Maintains the Morning DJ workspace memory, knowledge base, mistakes log, and
  todo list. Use at the start of any work session, whenever an error or wrong
  assumption occurs, or whenever a new technical learning is confirmed.
---

# Project Memory and Learning Workflow

Keep the project's persistent brain accurate and up to date across sessions.

## Steps

1. **Session Start Sync:** Read `docs/HISTORY.md`, `docs/PROJECT_SPEC.md`, `docs/MEMORY.md`, `docs/MISTAKES.md`, `docs/TODO.md`, and `docs/KNOWLEDGE_BASE.md` before planning or editing code.
2. **Record Mistakes Immediately:** Whenever a command fails, an API behaves unexpectedly, or an assumption proves wrong, append an entry to `docs/MISTAKES.md` using its standard format (`Date`, `Context`, `Mistake / Trap`, `Root Cause`, `Rule / Prevention`).
3. **Update Knowledge Base & Skills:** When discovering verified API limits, SDK patterns, or workarounds, document them concisely in `docs/KNOWLEDGE_BASE.md` or update the relevant skill under `.agents/skills/`.
4. **Update Progress & History:** Mark completed items in `docs/TODO.md` and `docs/TESTS.md` only after running and observing actual verification checks, and append every milestone, decision, and PR outcome to `docs/HISTORY.md` so future agents have full cold-start context.
5. **Pre-Commit, PR & Auto-Merge Audit:** Never commit or push directly to `main` (or `master`). Always work on a dedicated branch (`feat/...`, `fix/...`, `docs/...`, `chore/...`), inspect `git status` and `git diff --cached --stat` before committing, push the branch (`origin/<branch>`), open a PR via `gh pr create` with a description tailored to the change type (`feat`, `fix`, `docs`, `chore`), execute the **Files Changed** check + **Correct-File Gate** (fixing any wrong/missing files on the branch before proceeding), post substantive **PR Review comments** (`gh pr review --comment`), and merge via `gh pr merge --merge --delete-branch` so rollbacks stay clean.

## Validation

- Confirm no secrets, tokens, or personal credentials were written to any Markdown file or staged in git.
- Confirm `docs/TODO.md` status matches the current state of the codebase.
- Confirm `git status` shows no unintended untracked/staged files before pushing.

