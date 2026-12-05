# Morning DJ (Working Name)

Personal, **100% official-API** music recommendation engine that learns from your **YouTube Music** library, wakes you up on **Amazon Echo (Alexa)** with a 2x–3x 30-second song preview, lets you swap to a **different vibe** by voice, and saves liked songs back to **YouTube Music** + sends the full link to **Telegram**—all inside the **AWS Always Free Tier**.

---

## Project Layout

```text
morning-dj/
├── .agents/                         # Antigravity project rules & skills
├── AGENT_README.md                  # Cold-start handoff README for AI Agent sessions
├── GEMINI.md                        # Always-active workspace rules
├── pom.xml                          # Parent Maven project (Java 21 target bytecode)
├── core/                            # Domain models, recommender, API clients, DynamoDB repo
├── recommender-lambda/              # 2:00 AM EventBridge cron Lambda
├── alexa-lambda/                    # Private Alexa Custom Skill Lambda (ASK SDK v2)
├── infra/                           # AWS SAM / CloudFormation deployment templates
└── docs/
    ├── HISTORY.md                   # Chronological project history, PR log & cold-start agent handoff
    ├── PROJECT_SPEC.md              # Unified pre-dev specification, flows & mistake-prevention blueprint
    ├── ARCHITECTURE_OPTIONS.md      # Design patterns, tech comparisons & zero-cost enhancements
    ├── TODO.md                      # Step-by-step build roadmap
    ├── MEMORY.md                    # Project decisions & preferences
    ├── KNOWLEDGE_BASE.md            # Verified API specs, quotas, patterns & Telegram template
    ├── MISTAKES.md                  # Mistakes & pre-mortem traps log
    ├── TESTS.md                     # Unit, edge-case & E2E verification plan
    └── architecture-diagrams/       # PNG visuals & Mermaid diagrams
```

## Documentation & Diagrams

- [AI Agent Handoff README](AGENT_README.md)
- [Project History & Agent Handoff](docs/HISTORY.md)
- [Project Specification & Pre-Dev Blueprint](docs/PROJECT_SPEC.md)
- [Architecture Options & Enhancements](docs/ARCHITECTURE_OPTIONS.md)
- [System Architecture Diagrams](docs/architecture-diagrams/README.md)
- [To-Do Roadmap](docs/TODO.md)
- [Knowledge Base](docs/KNOWLEDGE_BASE.md)
- [Test Plan](docs/TESTS.md)

