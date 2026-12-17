# AI PR Architect Guardrail

An AI-assisted pull request review workbench that combines deterministic Java AST checks, Spring AI model reasoning, GitHub PR data, and an Angular dashboard.

> **Project status:** Local-development prototype (`1.0.0-SNAPSHOT`). Findings and generated tests are suggestions for a human reviewer. This project is not a replacement for required code review, CI, or security testing.

## What it does

- Accepts GitHub pull request URLs through the dashboard or `POST /api/reviews`.
- Accepts signed GitHub `pull_request` webhooks at `POST /api/webhooks/github`.
- Fetches live PR metadata, changed-file diffs, and a bounded number of changed Java source files from GitHub.
- Uses the MCP code-inspector server for deterministic Java AST checks and makes a JUnit 5 syntax-validation tool available to the review agent.
- Uses a Spring AI `ChatClient` with local Ollama inference or a cloud profile using Google Gemini by default (Anthropic is also selectable).
- Stores review runs and findings in PostgreSQL.
- Displays status, summaries, findings, suggested fixes, and generated test drafts in the Angular dashboard.

## Working Screenshot

![AI PR Architect Guardrail dashboard showing a completed review](docs/images/dashboard-working.png)

The dashboard screenshot shows the completed `spring-projects/spring-petclinic` PR #2681 review.

## Local development architecture

```mermaid
flowchart LR
    GH[GitHub PR / webhook] --> API[PR review orchestrator<br/>Spring Boot :8080]
    UI[Angular dashboard :4200] -->|REST| API
    API -->|GitHub REST API| GH
    API -->|MCP Streamable HTTP| MCP[Java code inspector<br/>Spring Boot :8081]
    API -->|JPA| DB[(PostgreSQL :5432)]
    API -->|Spring AI ChatClient| MODEL[Ollama local<br/>or Gemini / Anthropic cloud]
    REDIS[(Redis :6379<br/>reserved / not currently used)] -.-> API
```

The review pipeline and component responsibilities are described in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). The design decisions and data/API contracts are in [docs/SDD.md](docs/SDD.md).

## Technology

- Java 21, Gradle 8.14 wrapper, Groovy DSL
- Spring Boot 4.2.0, Spring AI 2.1.0
- JavaParser 3.28.2
- PostgreSQL 16; Redis 7 is included in Compose but is not currently used by the application
- Angular 19
- Local model profile: Ollama `qwen2.5-coder:14b`
- Cloud profile default: Google Gemini `gemini-2.5-flash`; optional Anthropic `claude-sonnet-4-6`

## Get started

Follow [docs/SETUP.md](docs/SETUP.md) for a clean-clone setup, environment configuration, service startup, and a first PR review.

At a glance, you need JDK 21, Docker Compose, Node.js/npm, and either Ollama or a Google Gemini API key:

```powershell
docker compose up -d postgres
ollama pull qwen2.5-coder:14b
.\gradlew.bat :mcp-code-inspector-server:bootRun
.\gradlew.bat :pr-review-orchestrator:bootRun
```

Start the dashboard in another terminal:

```powershell
Set-Location .\review-dashboard-ui
npm ci
npm start
```

Open <http://localhost:4200>. The orchestrator uses the `local` profile by default.

## API overview

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/reviews` | Submit a GitHub PR URL; returns `202 Accepted` and a review summary |
| `GET` | `/api/reviews` | List review summaries, newest first |
| `GET` | `/api/reviews/{id}` | Retrieve a review and its findings |
| `POST` | `/api/webhooks/github` | Receive a signed GitHub `pull_request` webhook |

Review states are `PENDING`, `IN_PROGRESS`, `COMPLETED`, and `FAILED`. The dashboard polls active reviews and displays persisted failure messages. See [docs/SDD.md](docs/SDD.md#5-api-contracts) for request and response details.

## Render deployment

The root `render.yaml` Blueprint defines the MCP server, orchestrator, and Angular static site. The production dashboard build requires `API_BASE_URL`; the Blueprint supplies it from the orchestrator service URL. The cloud profile also requires Render's `PORT`, `MCP_SERVER_URL`, and `CORS_ALLOWED_ORIGINS` settings and has no localhost fallbacks. If the dashboard hostname differs from the Blueprint's configured origin, update `CORS_ALLOWED_ORIGINS` on the API service. See [docs/RUNBOOK.md](docs/RUNBOOK.md#render-blueprint) for setup and environment variables.

## Important limitations

- The MCP analyzer performs AST/syntax-oriented checks; it does not compile or execute reviewed code, resolve all symbols, or prove correctness.
- Generated test drafts are syntax-validated when the agent uses the available MCP tool, but are not compiled or run by the review workflow.
- LLM findings can be incomplete or incorrect. Review all findings and suggested changes manually.
- Local inference can take several minutes, especially on CPU-only hardware or during first model load. Do not treat a slow `IN_PROGRESS` status alone as a failure.
- The application has no user authentication or authorization. CORS only controls browser origins and is not authentication; do not expose the API publicly without adding access controls.
- PostgreSQL schema management uses Hibernate `ddl-auto: update`; a production deployment should use controlled database migrations.
- GitHub comment posting is disabled by default. Enabling it requires a token with appropriate write permission.

Further operational and security guidance is in [docs/RUNBOOK.md](docs/RUNBOOK.md).

## Repository layout

```text
ai-pr-architect-guardrail/
├── LICENSE
├── mcp-code-inspector-server/   # MCP tools and Java AST analysis
├── pr-review-orchestrator/      # Webhooks, REST API, GitHub client, AI, persistence
├── review-dashboard-ui/         # Angular 19 UI
├── docs/
│   ├── ARCHITECTURE.md
│   ├── images/
│   │   └── dashboard-working.png
│   ├── RUNBOOK.md
│   ├── SETUP.md
│   └── SDD.md
├── docker-compose.yml
├── settings.gradle
└── build.gradle
```

## Contributing and validation

```powershell
.\gradlew.bat test
Set-Location .\review-dashboard-ui
npm ci
npm run build
npm test
```

For a production frontend build, set `API_BASE_URL` to the deployed orchestrator's HTTPS `/api/reviews` URL and run `npm run build:production`. The production build fails if the URL is missing.

`npm test` requires a Chrome/Chromium installation available to Karma. See [docs/SETUP.md](docs/SETUP.md#6-build-and-test) for details.

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE) for details.
