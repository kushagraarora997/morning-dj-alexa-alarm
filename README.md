# Morning DJ (Working Name)

Personal, **100% official-API** music recommendation engine that learns from your **YouTube Music** library, wakes you up on **Amazon Echo (Alexa)** with a 2x–3x 30-second song preview, lets you swap to a **different vibe** by voice, and saves liked songs back to **YouTube Music** + sends the full link to **Telegram**—all inside the **AWS Always Free Tier**.

---

## Project Layout

```text
morning-dj/
├── .agents/                         # Antigravity project rules & skills
├── GEMINI.md                        # Always-active workspace rules
├── pom.xml                          # Parent Maven project (Java 21)
├── core/                            # Domain models, recommender, API clients, DynamoDB repo
├── recommender-lambda/              # 2:00 AM EventBridge cron Lambda
├── alexa-lambda/                    # Private Alexa Custom Skill Lambda (ASK SDK v2)
├── infra/                           # AWS SAM / CloudFormation deployment templates
└── docs/
    ├── TODO.md                      # Step-by-step build roadmap
    ├── MEMORY.md                    # Project decisions & preferences
    ├── KNOWLEDGE_BASE.md            # Verified API specs, quotas, patterns & Telegram template
    ├── MISTAKES.md                  # Mistakes & pre-mortem traps log
    ├── TESTS.md                     # Unit, edge-case & E2E verification plan
    └── architecture-diagrams/       # PNG visuals & Mermaid diagrams
```

## Documentation & Diagrams

- [System Architecture Diagrams](file:///C:/Users/kusha/.gemini/antigravity/scratch/morning-dj/docs/architecture-diagrams/README.md)
- [To-Do Roadmap](file:///C:/Users/kusha/.gemini/antigravity/scratch/morning-dj/docs/TODO.md)
- [Knowledge Base](file:///C:/Users/kusha/.gemini/antigravity/scratch/morning-dj/docs/KNOWLEDGE_BASE.md)
- [Test Plan](file:///C:/Users/kusha/.gemini/antigravity/scratch/morning-dj/docs/TESTS.md)

