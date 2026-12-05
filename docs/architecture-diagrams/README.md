# Morning DJ — Architecture Diagrams

This folder holds visual architecture diagrams (`.png`) and editable Mermaid diagrams for the **Morning DJ** project, kept in sync with [PROJECT_SPEC.md](../PROJECT_SPEC.md) and [ARCHITECTURE_OPTIONS.md](../ARCHITECTURE_OPTIONS.md).

## Generated Diagram Images

1. [01-overall-system-architecture.png](01-overall-system-architecture.png) — End-to-end serverless Java 21 (`ARM64` + SnapStart `:live`, `ap-south-1`) architecture: Nightly Recommender Pipeline, Single-Table Provisioned DynamoDB, On-Demand Preview Refresh, and Morning Alexa + Telegram feedback.
2. [02-voice-feedback-and-loop-flow.png](02-voice-feedback-and-loop-flow.png) — Morning 30-second 2x–3x directive-only preview loop, `SLATE#LATEST` fallback, `PRIMARY -> BACKUP_2 -> BACKUP_3` state machine, `PlaybackFailed` recovery, and idempotent `"Save this song"` YouTube + Telegram flow.

---

## Editable Mermaid Diagrams

### 1. Overall System Architecture

```mermaid
flowchart TB
    subgraph Nightly["Nightly Recommender Pipeline (2:00 AM IST via Clock/Asia_Kolkata)"]
        EB["AWS EventBridge Scheduler<br/>(Free Tier Cron)"] --> RL["recommender-lambda<br/>(Java 21, ARM64, Pre-resolves YT IDs)"]
        YT_R["YouTube Data API v3<br/>(OAuth2: LL Likes cat=10 & Playlists)"] --> RL
        LF["Last.fm, ListenBrainz & MusicBrainz<br/>(Discovery + Anti-AI Filter)"] --> RL
        IT["iTunes Search / Deezer APIs<br/>(30s HTTPS Previews + Immutable Track IDs)"] --> RL
    end

    RL -->|"Write Pick #1, Backup #2 (Diff Vibe), Backup #3 + SLATE#LATEST"| DDB[("Amazon DynamoDB Single-Table<br/>Provisioned Free Tier <= 25 RCU/WCU")]
    RL -.->|"Alert on Failure / OAuth Expiry"| TG
    SSM["AWS SSM Parameter Store<br/>(OAuth, Last.fm, Telegram Secrets)"] -.-> RL
    SSM -.-> AL

    subgraph Morning["Morning Playback & Voice Feedback (7:00 AM IST)"]
        AR["Alexa Scheduled Routine<br/>(7:00 AM)"] --> ECHO["Amazon Echo Speaker"]
        ECHO <-->|"ASK SDK v2 AudioPlayer & Intents"| AL["alexa-lambda<br/>(Java 21, ARM64, SnapStart :live)"]
        DDB <-->|"Read Slate / SLATE#LATEST / Log Skip & Save"| AL
        AL <-->|"On-Demand Preview Refresh (iTunes lookup / Deezer track)"| IT
        AL -->|"Idempotent Save: videos.rate + playlistItems.insert"| YT_W["YouTube Data API v3<br/>(Likes + 'Alexa Morning Discography')"]
        AL -->|"Idempotent Save: HTML Card + YT Music Link"| TG["Telegram Bot API<br/>($0 Forever)"]
    end
```

### 2. Wake-Up 3x Preview Loop & Voice Feedback State Machine

```mermaid
sequenceDiagram
    actor User
    participant Echo as Amazon Echo
    participant Skill as alexa-lambda (Java 21 SnapStart :live)
    participant DB as DynamoDB (Single-Table)
    participant Prev as iTunes / Deezer Lookup
    participant YT as YouTube Data API v3
    participant TG as Telegram Bot API

    Note over Echo,Skill: 7:00 AM Scheduled Routine: "open morning dj"
    Echo->>Skill: LaunchRequest
    Skill->>DB: Load today's slate (or SLATE#LATEST fallback)
    Skill->>Prev: Refresh fresh HTTPS preview URL if needed (e.g. Deezer hdnea)
    Skill-->>Echo: Speak DJ reason intro + StandardCard + AudioPlayer.Play (PRIMARY, Loop 1)

    loop Up to 2x-3x loops (Directive-only, NO outputSpeech)
        Echo->>Skill: PlaybackNearlyFinished (date|SLOT|loopCount)
        Skill-->>Echo: AudioPlayer.Play ENQUEUE (loopCount + 1)
    end

    alt User says "Alexa, next" / "Change the song"
        User->>Echo: "Alexa, next"
        Echo->>Skill: AMAZON.NextIntent / ChangeSongIntent
        Skill->>DB: Mark active slot SKIPPED, advance PRIMARY -> BACKUP_2 -> BACKUP_3
        Skill-->>Echo: AudioPlayer.Play REPLACE_ALL (Next Slot, Loop 1)
    else Stream Error (PlaybackFailed)
        Echo->>Skill: PlaybackFailed
        Skill->>DB: Switch activeSlot -> BACKUP_3
        Skill-->>Echo: AudioPlayer.Play REPLACE_ALL (BACKUP_3, Loop 1)
    else User says "Alexa, ask Morning DJ to save this song"
        User->>Echo: "Save this song"
        Echo->>Skill: SaveSongIntent
        Skill->>DB: Idempotency Check (already SAVED?)
        opt Not yet saved
            Skill->>YT: videos.rate (like) + playlistItems.insert (cached videoId)
            Skill->>TG: sendMessage (HTML-escaped card + YT Music URL)
            Skill->>DB: Mark active slot SAVED
        end
        Skill-->>Echo: Speak "Saved to YouTube Music and sent to Telegram!"
    end
```
