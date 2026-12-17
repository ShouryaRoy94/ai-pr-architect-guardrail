# Architecture and Review Flow

## System context (local development)

```mermaid
flowchart LR
    Reviewer[Reviewer] --> UI[Angular dashboard<br/>localhost:4200]
    GitHub[GitHub repository] -->|Signed pull_request webhook| ORCH
    UI -->|REST API| ORCH[PR review orchestrator<br/>Spring Boot :8080]
    ORCH -->|GitHub REST API<br/>metadata, files, contents, optional comments| GitHub
    ORCH -->|MCP Streamable HTTP| MCP[MCP code inspector<br/>Spring Boot :8081]
    ORCH -->|JPA| PG[(PostgreSQL :5432)]
    ORCH -->|ChatClient| LLM[Ollama :11434<br/>or Gemini / Anthropic cloud]
    REDIS[(Redis :6379)] -. reserved; not currently connected .-> ORCH
```

## Component responsibilities

### Dashboard

The Angular app submits PR URLs to `POST /api/reviews`, retrieves list/detail data, polls a selected review while it is `PENDING` or `IN_PROGRESS`, and renders its summary and findings. Severity filters and copy actions are client-side UI behavior.

### Orchestrator

The Spring Boot service is the workflow owner. It validates URL submissions, verifies webhook signatures, fetches live PR context, invokes MCP analysis and model reasoning, persists state/findings, and optionally posts a PR comment. Review work is asynchronous relative to the initial submission response.

### MCP code inspector

The MCP server exposes two synchronous tools:

1. `inspect_java_class_ast` parses Java 21 source and returns class metadata, method signatures, complexity estimates, and deterministic findings.
2. `validate_junit5_test_syntax` parses generated Java test source and returns syntax validity/errors.

The syntax tool does not resolve dependencies, compile tests, or execute them.

### Persistence and infrastructure

PostgreSQL stores review records and findings. Docker Compose also starts Redis, but the application currently has no Redis client, cache, or queue configured. PostgreSQL and Redis data are stored in named Docker volumes.

## End-to-end sequence

```mermaid
sequenceDiagram
    actor Reviewer
    participant UI as Angular dashboard
    participant API as Orchestrator
    participant DB as PostgreSQL
    participant GH as GitHub REST API
    participant MCP as MCP inspector
    participant AI as Ollama / Anthropic

    Reviewer->>UI: Submit GitHub PR URL
    UI->>API: POST /api/reviews
    API->>API: Validate HTTPS github.com PR URL
    API->>DB: Save review as PENDING
    API-->>UI: 202 Accepted + review ID
    API-->>API: Start asynchronous review
    API->>DB: Set IN_PROGRESS
    API->>GH: Fetch PR metadata and changed files
    GH-->>API: Title, head SHA, diff list
    API->>GH: Fetch selected changed Java sources
    GH-->>API: Java source at PR head
    loop Each fetched Java file
        API->>MCP: inspect_java_class_ast
        MCP-->>API: AST report and deterministic findings
    end
    API->>AI: Review prompt with PR context and AST results
    AI-->>API: Structured summary, findings, test drafts
    opt Generated test syntax validation tool is invoked
        AI->>MCP: validate_junit5_test_syntax
        MCP-->>AI: Syntax result
    end
    API->>DB: Persist findings and COMPLETED state
    opt Comment posting enabled
        API->>GH: Post PR issue comment
    end
    loop While review is active
        UI->>API: GET /api/reviews/{id}
        API->>DB: Read current review state
        DB-->>API: State and results
        API-->>UI: Current review response
    end
```

## Trust boundaries and data flow

- The dashboard communicates with the local orchestrator over HTTP during development. The API currently has no authentication.
- Webhook requests cross an external trust boundary and are accepted only after HMAC-SHA256 signature verification.
- PR source code and diffs are fetched from GitHub. They become model prompt content.
- In the local profile, prompt content is sent to the configured Ollama endpoint. The cloud profile uses Google Gemini by default and can select Anthropic with `SPRING_AI_MODEL_CHAT`.
- Review summaries, errors, generated test drafts, and findings are persisted in PostgreSQL.
- Optional PR comment publishing crosses back into GitHub with the configured token.

## Runtime ports

| Service | Port | Notes |
|---|---:|---|
| Angular dashboard | 4200 | Development server |
| Orchestrator | 8080 | REST and webhook routes |
| MCP inspector | 8081 | Streamable HTTP MCP server |
| PostgreSQL | 5432 | Local Compose database |
| Redis | 6379 | Compose service; unused by current application |
| Ollama | 11434 | Local model server |

These are local-development addresses and port defaults. The cloud Spring profile requires the deployed `PORT`, `MCP_SERVER_URL`, and `CORS_ALLOWED_ORIGINS` values and does not inherit local service URLs.

## Failure and latency behavior

The review record is saved before model inference, and the dashboard polls persisted state. GitHub/API, MCP, parsing, or model exceptions are recorded as `FAILED` with an error message. Local model responses can take several minutes. At present, there is no dedicated bounded review executor or explicit Ollama request timeout; the MCP client's configured 60-second timeout applies only to MCP calls.

## Deliberate design boundaries

- AST rules provide deterministic, explainable checks; the language model provides contextual suggestions.
- The AST analyzer inspects a primary Java class and selected method/field patterns; it is not a full compiler or symbol-resolution engine.
- Generated JUnit 5/Mockito text is a draft. Syntax validation is not compilation or execution.
- Redis is reserved for a future queue/cache integration and is not part of the current review path.
