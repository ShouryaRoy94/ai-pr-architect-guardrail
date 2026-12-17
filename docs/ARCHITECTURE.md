# Production Deployment Architecture

This document describes the deployed topology represented by the repository's Render Blueprint. It distinguishes deployed services from local-development addresses and records the remaining security and reliability gaps.

## System context

```mermaid
flowchart LR
    Browser[Reviewer browser] -->|HTTPS| UI[Angular static site<br/>Render]
    UI -->|HTTPS REST<br/>API_BASE_URL| API[PR review orchestrator<br/>Render Web Service]
    GH[GitHub PR / webhook] -->|Signed pull_request webhook<br/>optional| API
    API -->|GitHub REST API| GH
    API -->|Streamable HTTP<br/>MCP_SERVER_URL| MCP[Java code inspector<br/>Render Web Service]
    API -->|JDBC / TLS<br/>DATABASE_URL| DB[(Managed PostgreSQL<br/>external provider)]
    API -->|HTTPS<br/>API key authentication| LLM[Google Gemini]
```

The Render Blueprint provisions the static dashboard and two Java web services. PostgreSQL is external and is not provisioned by `render.yaml`; the operator supplies a compatible database and credentials. Render assigns the web-service `PORT`. Service-to-service URLs and the dashboard API URL are configured through the Blueprint and environment variables.

The cloud profile must use deployed URLs only. `MCP_SERVER_URL`, `CORS_ALLOWED_ORIGINS`, and `PORT` are required; the production Angular build requires `API_BASE_URL`. No cloud configuration falls back to localhost.

## Components and trust boundaries

### Dashboard

The Angular 19 static site is delivered over HTTPS. The production build writes the supplied `API_BASE_URL` to a runtime configuration file. It calls the orchestrator's review REST endpoints and polls active reviews.

### Orchestrator

The Spring Boot service owns review intake and processing. It validates PR URLs, verifies signed webhooks, calls the GitHub REST API, coordinates MCP analysis and model reasoning, and persists review records and findings. Review work runs asynchronously after the initial `202 Accepted` response.

The service has no user authentication or authorization. CORS restricts which browser origins can read responses, but does not prevent non-browser clients from calling the API.

### MCP code inspector

The Spring Boot service exposes stateless Streamable HTTP MCP tools:

- `inspect_java_class_ast` parses Java source and returns class metadata, method signatures, complexity estimates, and deterministic findings.
- `validate_junit5_test_syntax` parses generated Java test source and reports syntax errors.

The analyzer does not compile reviewed code, resolve all symbols, or execute generated tests. If an individual MCP AST inspection fails after a bounded retry for transient transport errors, the review continues without that file's AST report and instructs the model to review only the supplied diff and source.

### External dependencies

- **GitHub:** PR metadata, changed files, file contents, and optional issue comments.
- **Managed PostgreSQL:** durable review state and findings, using a JDBC URL supplied to the orchestrator.
- **Google Gemini:** default cloud model (`gemini-3.5-flash-lite`); Anthropic can be selected with `SPRING_AI_MODEL_CHAT=anthropic`.
- **Render:** static hosting and Java web services. Free instances may sleep when idle.

## Review flow

```mermaid
sequenceDiagram
    actor Reviewer
    participant UI as Dashboard (HTTPS)
    participant API as Orchestrator (Render)
    participant DB as Managed PostgreSQL
    participant GH as GitHub API
    participant MCP as MCP inspector (Render)
    participant AI as Gemini / Anthropic

    Reviewer->>UI: Submit public PR URL
    UI->>API: POST /api/reviews
    API->>API: Validate GitHub PR URL
    API->>DB: Save PENDING review
    API-->>UI: 202 Accepted + review ID
    API->>DB: Set IN_PROGRESS
    API->>GH: Fetch metadata, changed files, selected sources
    GH-->>API: PR data and source
    loop Selected Java files
        API->>MCP: inspect_java_class_ast
        MCP-->>API: AST report and deterministic findings
    end
    API->>AI: Review prompt with PR context and AST results
    AI-->>API: Summary, findings, and test drafts
    opt Syntax validation requested by model
        AI->>MCP: validate_junit5_test_syntax
        MCP-->>AI: Syntax result
    end
    API->>DB: Persist findings and terminal state
    opt Comment posting enabled
        API->>GH: Post PR issue comment
    end
    loop While review is active
        UI->>API: GET /api/reviews/{id}
        API->>DB: Read current state
        DB-->>API: Review state and results
        API-->>UI: Current review response
    end
```

## Startup dependencies and cold starts

The cloud profile disables eager MCP client initialization so the orchestrator can bind its web port without waiting for the MCP handshake. MCP requests use a 60-second timeout. The MCP service still needs to be reachable when reviews invoke its tools; on a free plan, a sleeping service can add latency or cause a review to fail if it does not wake within the timeout. The local profile keeps the default eager initialization behavior, so start MCP before the local orchestrator. See the [runbook](RUNBOOK.md#orchestrator-fails-during-startup).

## Production settings

| Variable | Consumer | Purpose |
|---|---|---|
| `PORT` | Orchestrator and MCP | Render-assigned HTTP port |
| `DATABASE_URL` | Orchestrator | PostgreSQL JDBC connection string |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | Orchestrator | Database authentication |
| `MCP_SERVER_URL` | Orchestrator | HTTPS base URL for the MCP service |
| `CORS_ALLOWED_ORIGINS` | Orchestrator | Exact frontend origin(s); comma-separated values supported |
| `API_BASE_URL` | Dashboard build | Orchestrator HTTPS `/api/reviews` URL |
| `GOOGLE_API_KEY` | Orchestrator | Gemini Developer API credential |
| `GOOGLE_MODEL` | Orchestrator | Gemini model; defaults to `gemini-3.5-flash-lite` |
| `SPRING_AI_MODEL_CHAT` | Orchestrator | Cloud model provider; defaults to `google-genai` |
| `GITHUB_TOKEN` | Orchestrator | GitHub API authentication and optional comment posting |
| `GITHUB_WEBHOOK_SECRET` | Orchestrator | HMAC verification of GitHub webhook requests |
| `GUARDRAIL_GITHUB_POSTCOMMENTS` | Orchestrator | Server-wide comment-posting default; false in Blueprint |

Use the [operations runbook](RUNBOOK.md) for deployment steps and current Blueprint values.

## Local development

Local-only ports and URLs belong to `application-local.yml`, Docker Compose, and the Angular development configuration. They are not production defaults. Follow [LOCAL-DEVELOPMENT.md](LOCAL-DEVELOPMENT.md) to run the services locally.

## Operational and security gaps

- No application authentication, authorization, tenant isolation, or rate limiting.
- No production readiness/health endpoint or centralized metrics/tracing.
- No versioned database migrations; Hibernate currently uses `ddl-auto: update`.
- No durable job queue, bounded review executor, retry policy, or stale-review recovery.
- Free hosting can sleep and create cold-start latency; MCP startup currently depends on a reachable MCP service.
- The API accepts public requests and can incur model/GitHub costs or quota use; use only for controlled evaluation until access controls are implemented.
- PR source code and diffs are sent to the configured cloud model provider in cloud mode; confirm data handling first.
- Model output is probabilistic. Human review remains mandatory.
