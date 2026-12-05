# Morning DJ — Architecture Diagrams

This folder holds visual architecture diagrams (`.png`) and editable Mermaid diagrams for the **Morning DJ** project.

## Generated Diagram Images

1. [01-overall-system-architecture.png](file:///C:/Users/kusha/.gemini/antigravity/scratch/morning-dj/docs/architecture-diagrams/01-overall-system-architecture.png) — End-to-end serverless Java 21 architecture (Nightly Recommender Pipeline + Morning Alexa Skill + Free-Tier AWS & Official APIs).
2. [02-voice-feedback-and-loop-flow.png](file:///C:/Users/kusha/.gemini/antigravity/scratch/morning-dj/docs/architecture-diagrams/02-voice-feedback-and-loop-flow.png) — Morning 30-second 2x–3x preview loop, `"Alexa, next"` different-vibe fallback, and `"Save this song"` YouTube + Telegram flow.

---

## Editable Mermaid Diagrams

### 1. Overall System Architecture

```mermaid
flowchart TB
    subgraph Nightly["Nightly Recommender Pipeline (2:00 AM IST)"]
        EB["AWS EventBridge Scheduler<br/>(Free Tier Cron)"] --> RL["recommender-lambda<br/>(Java 21)"]
        YT_R["YouTube Data API v3<br/>(OAuth2: LL Likes & Playlists)"] --> RL
        LF["Last.fm & MusicBrainz APIs<br/>(Discovery + Anti-AI Filter)"] --> RL
        IT["iTunes Search / Deezer APIs<br/>(Official 30s HTTPS Previews)"] --> RL
    end

    RL -->|"Write Pick #1, Backup #2 (Diff Vibe), Backup #3"| DDB[("Amazon DynamoDB<br/>Provisioned Free Tier <= 25 RCU/WCU")]
    SSM["AWS SSM Parameter Store<br/>(OAuth, Last.fm, Telegram Secrets)"] -.-> RL
    SSM -.-> AL

    subgraph Morning["Morning Playback & Voice Feedback (7:00 AM)"]
        AR["Alexa Scheduled Routine<br/>(7:00 AM)"] --> ECHO["Amazon Echo Speaker"]
        ECHO <-->|"ASK SDK v2 AudioPlayer & Intents"| AL["alexa-lambda<br/>(Java 21 Private Skill)"]
        DDB <-->|"Read Slate / Log Skip & Save"| AL
        AL -->|"Save: videos.rate + playlistItems.insert"| YT_W["YouTube Data API v3<br/>(Likes + 'Alexa Morning Discography')"]
        AL -->|"Save: HTML Card + YT Music Link"| TG["Telegram Bot API<br/>($0 Forever)"]
    end
```

### 2. Wake-Up 3x Preview Loop & Voice Feedback Sequence

```mermaid
sequenceDiagram
    actor User
    participant Echo as Amazon Echo
    participant Skill as alexa-lambda (Java 21)
    participant DB as DynamoDB
    participant YT as YouTube Data API v3
    participant TG as Telegram Bot API

    Note over Echo,Skill: 7:00 AM Scheduled Routine: "open morning dj"
    Echo->>Skill: LaunchRequest
    Skill->>DB: Load today's slate (Pick #1)
    Skill-->>Echo: Speak DJ intro + AudioPlayer.Play (Pick #1, Loop 1)

    loop Up to 2x-3x loops
        Echo->>Skill: PlaybackNearlyFinished (Loop N)
        Skill-->>Echo: AudioPlayer.Play ENQUEUE (Loop N+1)
    end

    alt User says "Alexa, next" / "Change the song"
        User->>Echo: "Alexa, next"
        Echo->>Skill: AMAZON.NextIntent / ChangeSongIntent
        Skill->>DB: Mark Pick #1 SKIPPED, switch activeSlot = BACKUP_2
        Skill-->>Echo: AudioPlayer.Play REPLACE_ALL (Backup #2 Different Vibe, Loop 1)
    else User says "Alexa, ask Morning DJ to save this song"
        User->>Echo: "Save this song"
        Echo->>Skill: SaveSongIntent
        Skill->>DB: Read active track + mark SAVED
        Skill->>YT: videos.rate (like) + playlistItems.insert
        Skill->>TG: sendMessage (HTML template + YT Music URL)
        Skill-->>Echo: Speak "Saved to YouTube Music and sent to Telegram!"
    end
```

