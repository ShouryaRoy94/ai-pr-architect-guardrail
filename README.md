<div align="center">
  <h1>🤖 AI PR Architect Guardrail</h1>
  <p><strong>Bring deterministic code analysis and AI-powered insights to your pull request reviews.</strong></p>
  <p>
    <a href="https://review-dashboard-ui.onrender.com"><img src="https://img.shields.io/badge/Live_Dashboard-Open-6C63FF?style=for-the-badge" alt="Open the live dashboard"></a>
    <img src="https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21">
    <img src="https://img.shields.io/badge/Spring_Boot-4.2.0-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 4.2.0">
    <img src="https://img.shields.io/badge/Angular-19-DD0031?style=for-the-badge&logo=angular&logoColor=white" alt="Angular 19">
    <img src="https://img.shields.io/badge/PostgreSQL-16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white" alt="PostgreSQL 16">
  </p>
</div>

> **Evaluation prototype:** Findings and generated drafts are suggestions for human review. See [Important limitations](#important-limitations) before using the live dashboard.

## 🏗️ Production deployment architecture

```mermaid
flowchart LR
    Reviewer[Reviewer browser] -->|HTTPS| UI[Angular static site<br/>Render]
    UI -->|HTTPS REST<br/>API_BASE_URL| API[PR review orchestrator<br/>Render Web Service]
    GitHub[GitHub PR / webhook] -->|Signed webhook<br/>optional| API
    API -->|GitHub REST API| GitHub
    API -->|Streamable HTTP MCP<br/>MCP_SERVER_URL| MCP[Java code inspector<br/>Render Web Service]
    API -->|JDBC / TLS| DB[(Managed PostgreSQL<br/>configured externally)]
    API -->|HTTPS| MODEL[Google Gemini]
```

The Render Blueprint defines the dashboard, orchestrator, and MCP server. PostgreSQL is external to the Blueprint and must be provided separately. The application reads provider credentials and service URLs from deployment environment variables; production profiles and builds do not use localhost fallbacks.

See [ARCHITECTURE](docs/ARCHITECTURE.md) for runtime flows and trust boundaries, [SETUP](docs/SETUP.md) for production deployment, [RUNBOOK](docs/RUNBOOK.md) for operations and incident diagnosis, and [LOCAL-DEVELOPMENT](docs/LOCAL-DEVELOPMENT.md) for local development.

## ✨ What it does

- Accepts GitHub PR URLs through the dashboard or `POST /api/reviews`.
- Accepts signed GitHub `pull_request` webhooks at `POST /api/webhooks/github`.
- Fetches PR metadata, changed-file diffs, and a bounded number of changed Java source files from GitHub.
- Uses the MCP code inspector for deterministic Java AST analysis and JUnit 5 syntax validation.
- Uses Google Gemini (`gemini-3.5-flash-lite`) by default in the cloud profile; Anthropic is selectable. Local development can use Ollama (`qwen2.5-coder:14b`).
- Persists review lifecycle state, summaries, and findings in PostgreSQL.
- Displays review status and findings in the Angular dashboard.

## 🎬 Screenshots and demo

### 📊 Dashboard

![AI PR Architect Guardrail dashboard showing a completed review](docs/images/dashboard-working.png)

The screenshot shows a completed review of the public `spring-projects/spring-petclinic` PR #2681.

### ▶️ Watch the walkthrough

[![Watch the PR Architect Guardrail walkthrough on YouTube](https://img.youtube.com/vi/z-ZtC_YoW5E/hqdefault.jpg)](https://www.youtube.com/watch?v=z-ZtC_YoW5E)

Click the preview to stream the pull request review walkthrough on YouTube.

## 🧰 Technology

- Java 21, Gradle 8.14 wrapper, Groovy DSL
- Spring Boot 4.2.0, Spring AI 2.1.0
- JavaParser 3.28.2
- PostgreSQL 16; Redis is present in local Compose but is not used by the application
- Angular 19
- Cloud model default: Google Gemini `gemini-3.5-flash-lite`; Anthropic is optional
- Local model option: Ollama `qwen2.5-coder:14b`

## ☁️ Render deployment

1. For a fresh deployment, connect the repository to Render and create services from the root [`render.yaml`](render.yaml). If API/MCP services already exist, configure or sync those services instead of creating duplicates.
2. Provide an external PostgreSQL database and set `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` on the orchestrator.
3. Enter the required secrets in Render: `GOOGLE_API_KEY`, `GITHUB_TOKEN`, and `GITHUB_WEBHOOK_SECRET`.
4. Confirm Render's service URL variables and dashboard origin: `MCP_SERVER_URL`, `API_BASE_URL`, and `CORS_ALLOWED_ORIGINS`.
5. Deploy the MCP service and orchestrator. The cloud profile does not wait for MCP initialization before opening the API port; MCP must be available when a review invokes its tools.

`sync: false` in the Blueprint means Render prompts for a value; it does not set the environment variable to the literal string `false`. For the static site, use `npm ci && npm run build:production` and set `API_BASE_URL` to the orchestrator's HTTPS `/api/reviews` URL. The production build rejects missing, non-HTTPS, or loopback URLs. If the live dashboard still calls localhost, verify the Render build command and `API_BASE_URL`, then trigger a fresh deploy. Details and troubleshooting steps are in the [deployment runbook](docs/RUNBOOK.md#render-deployment).

## 🔌 API overview

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/reviews` | Submit a GitHub PR URL; returns `202 Accepted` and a review summary |
| `GET` | `/api/reviews` | List review summaries, newest first |
| `GET` | `/api/reviews/{id}` | Retrieve a review and its findings |
| `POST` | `/api/webhooks/github` | Receive a signed GitHub `pull_request` webhook |

Review states are `PENDING`, `IN_PROGRESS`, `COMPLETED`, and `FAILED`.

## 🔄 Review state

| State | Meaning |
|---|---|
| `PENDING` | Accepted and awaiting processing |
| `IN_PROGRESS` | GitHub fetch, MCP inspection, or model review is underway |
| `COMPLETED` | Summary and findings were persisted |
| `FAILED` | Processing failed; inspect the persisted error and service logs |

The dashboard polls active reviews and displays persisted failure messages. Review processing continues asynchronously after the initial `202 Accepted` response.

## ⚠️ Important limitations

- The API has no user authentication or authorization. CORS is not an access-control mechanism. Do not expose it to untrusted users without adding authentication and authorization.
- The cloud deployment processes PR source and diffs with the configured model provider. Obtain data-handling approval before sending private or sensitive code.
- GitHub comment posting is disabled by default. Keep it disabled unless the token and deployment are intentionally authorized to write comments.
- Hibernate `ddl-auto: update` is still used; production deployments should move to versioned database migrations and a controlled schema strategy.
- There is no dedicated health/readiness endpoint, retry queue, stale-review recovery, or bounded model concurrency policy.
- Render free services can sleep. The first request may incur cold-start latency, and an unavailable/sleeping MCP service can prevent the orchestrator from starting.
- Deterministic analysis is limited to selected Java AST patterns. Generated test drafts are syntax-checked only when the agent uses the tool; they are not compiled or executed.

This deployment is appropriate for controlled evaluation with public, non-sensitive repositories—not as a replacement for required code review, CI, SAST/DAST, or merge protection.

## 🗂️ Repo layout

```text
ai-pr-architect-guardrail/
├── mcp-code-inspector-server/   # Java AST analysis and MCP tools
├── pr-review-orchestrator/      # REST API, webhooks, model, persistence
├── review-dashboard-ui/         # Angular 19 dashboard
├── docs/
│   ├── ARCHITECTURE.md          # Production deployment topology and flows
│   ├── LOCAL-DEVELOPMENT.md     # Local workstation setup
│   ├── RUNBOOK.md               # Production operations and troubleshooting
│   ├── SETUP.md                 # Render deployment setup
│   └── SDD.md                   # Solution design and API contracts
├── render.yaml                  # Render Blueprint
├── docker-compose.yml           # Local infrastructure
├── settings.gradle
└── build.gradle
```

## 🛠️ Local development and validation

For a local environment with Java 21, Docker Compose, Node.js/npm, PostgreSQL, and Ollama or a model-provider key, follow [LOCAL-DEVELOPMENT](docs/LOCAL-DEVELOPMENT.md).

```powershell
.\gradlew.bat test
Set-Location .\review-dashboard-ui
npm ci
npm test
```

For a production Angular build, set `API_BASE_URL` to the deployed orchestrator's HTTPS `/api/reviews` URL and use `npm run build:production`.

## 📄 License

See [LICENSE](LICENSE)
