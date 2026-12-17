# Solution Design Document

## Document control

| Field | Value |
|---|---|
| System | AI PR Architect Guardrail |
| Status | Prototype; Render Blueprint defines the cloud deployment topology |
| Version | `1.0.0-SNAPSHOT` |
| Runtime baseline | Java 21, Spring Boot 4.2.0, Spring AI 2.1.0, Gradle 8.14 |
| Client | Angular 19 |
| Persistence | PostgreSQL 16 |
| Local model | Ollama `qwen2.5-coder:14b` |
| Cloud model default | Google Gemini `gemini-3.5-flash-lite` |

## 1. Purpose and scope

The system accepts GitHub pull requests, obtains live PR data, applies deterministic Java source checks through an MCP server, asks a configured language model for review commentary and test drafts, persists results, and presents the results in a dashboard.

### Goals

- Provide both direct PR URL submission and signed GitHub webhook ingestion.
- Ground review prompts in GitHub PR metadata, changed-file patches, and selected source files.
- Combine deterministic AST checks with model-generated review suggestions.
- Persist lifecycle state and findings so the UI can poll independently of model latency.
- Allow local Ollama inference and a cloud profile with Google Gemini by default or Anthropic as an alternative.

### Out of scope

- Replacing human code review, CI, SAST/DAST, or merge protection.
- Compiling or executing generated tests.
- General multi-language AST analysis; deterministic inspection currently targets Java.
- User accounts, authorization, multi-tenant isolation, and production-grade operational controls.
- Redis-backed queues or cache behavior; Redis is provisioned in Compose but not used by the current application.

## 2. Requirements

### Functional

1. Accept an HTTPS `github.com` or `www.github.com` pull-request URL using the form `/owner/repository/pull/number`.
2. Accept signed GitHub `pull_request` webhook deliveries for `opened`, `synchronize`, and `reopened`.
3. Fetch PR metadata and changed-file data from the GitHub REST API.
4. Inspect selected changed Java sources through MCP when source is available.
5. Generate a review summary, findings, suggested fixes, and optional test drafts.
6. Store review runs and findings in PostgreSQL.
7. Expose review submission, list, and detail endpoints.
8. Display active/completed/failed status and findings in the Angular dashboard.
9. Allow optional GitHub issue comments when enabled by configuration or request override.

### Quality and security

- Reject invalid PR URLs and invalid webhook signatures.
- Avoid persisting review progress only in process memory; store status and results in PostgreSQL.
- Keep credentials in process environment variables rather than source-controlled configuration.
- Keep secrets in the deployment platform and restrict evaluation to intended repositories. The API has no user authentication or authorization and is not suitable for untrusted users.

## 3. System context and component design

See [ARCHITECTURE.md](ARCHITECTURE.md) for the deployed topology, trust boundaries, and end-to-end sequence.

### 3.1 `pr-review-orchestrator` — Render web service

Responsibilities:

- REST review API and GitHub webhook handler.
- GitHub URL parsing and GitHub REST API client.
- Webhook HMAC-SHA256 verification and delivery deduplication.
- Asynchronous review processing and lifecycle-state persistence.
- Spring AI `ChatClient` setup, MCP tool callbacks, and structured result mapping.
- PostgreSQL entities and repositories.

Render assigns the HTTP port through `PORT`. The local-development profile uses port `8080`.

### 3.2 `mcp-code-inspector-server` — Render web service

Exposes synchronous tools over stateless Streamable HTTP:

- `inspect_java_class_ast`: parse Java 21 source and return class metadata and deterministic findings.
- `validate_junit5_test_syntax`: parse a Java test source file and return syntax errors, if any.

The analyzer is AST-based and rule-driven; it does not compile source or resolve all symbol relationships.

The orchestrator connects to its stateless Streamable HTTP endpoint using `MCP_SERVER_URL`. Stateless transport avoids requiring session IDs to survive requests through the hosted service boundary. The local-development profile uses port `8081`.

### 3.3 `review-dashboard-ui` — Render static site

Angular 19 single-page application delivered over HTTPS. Its production build requires `API_BASE_URL`, which identifies the orchestrator's HTTPS `/api/reviews` endpoint. It submits PR URLs, retrieves review data, polls a selected review while active, filters findings by severity, and offers copy actions for suggested fixes and generated test drafts. Local development uses port `4200`.

### 3.4 External systems

- GitHub REST API for PR metadata, changed files, file contents, and optionally issue comments.
- Ollama over HTTP for local model inference, or Google Gemini by default (Anthropic selectable) through the cloud Spring profile.
- Externally provisioned PostgreSQL for durable review and finding records; the Render Blueprint does not create a database.
- Render for static hosting and Java web services.
- Redis container for future use; no application integration currently exists.

## 4. Processing design

### 4.1 Direct submission

1. The dashboard or API client sends `POST /api/reviews` with `prUrl` and optional `postComments`.
2. The URL parser validates scheme, host, path, and positive PR number.
3. The service persists a `PENDING` review record and starts asynchronous processing.
4. The worker persists `IN_PROGRESS`, fetches the PR from GitHub, and updates title, head SHA, and canonical URL.
5. It fetches the changed-file list (up to 100 files per GitHub API request) and, when possible, up to five changed Java source files. A fetched Java file larger than 100,000 characters fails processing.
6. Source files are submitted to `inspect_java_class_ast`. The agent receives the file/diff context and available AST reports and may use the syntax-validation tool for generated tests.
7. The result summary and findings are persisted and the status becomes `COMPLETED`.
8. If configured, a summary comment is posted to the PR.

### 4.2 Webhook submission

1. GitHub sends a `pull_request` event to `POST /api/webhooks/github`.
2. The service computes HMAC-SHA256 over the raw request body and compares it with `X-Hub-Signature-256`.
3. Unsupported event types/actions are acknowledged but ignored.
4. The `X-GitHub-Delivery` value is used as the unique delivery ID; a repeated delivery does not create a second record.
5. The same asynchronous processing path used by direct submissions performs the live GitHub fetch and review.

### 4.3 Model behavior and latency

The local profile uses Ollama and `qwen2.5-coder:14b`. The cloud profile selects Google Gemini by default; `SPRING_AI_MODEL_CHAT=anthropic` selects Anthropic instead. Model calls are synchronous within the asynchronous review worker, so request latency does not block the initial submit response but can delay the terminal state. Local CPU inference, first model load, and large prompts may take several minutes. The current implementation does not configure a dedicated bounded review executor or an explicit Ollama request timeout.

## 5. API contracts

### `POST /api/reviews`

Request:

```json
{
  "prUrl": "https://github.com/owner/repository/pull/123",
  "postComments": false
}
```

`postComments` is optional. When omitted, the server-wide `guardrail.github.post-comments` setting is used.

Returns `202 Accepted` with a review summary, including its `id`, `status`, PR metadata, and current findings. Invalid URL input returns `400 Bad Request`.

### `GET /api/reviews`

Returns review summaries ordered newest first.

### `GET /api/reviews/{id}`

Returns the requested review summary and findings. Returns `404 Not Found` when the ID does not exist.

### `POST /api/webhooks/github`

Headers: `X-GitHub-Event`, `X-GitHub-Delivery`, and `X-Hub-Signature-256`. The raw JSON body is validated before parsing. Valid supported deliveries return `202 Accepted`; invalid signatures return `401 Unauthorized`.

### Review summary shape

The API summary includes review ID, delivery ID, repository name, PR number/title/URL, head SHA, status, overall summary, error message, timestamps, and a list of findings. Findings include file path, optional line number, severity, category, comment, suggested fix, and optional generated test source.

## 6. Data design

### `pr_reviews`

`ReviewRecordEntity` stores the review lifecycle and PR metadata:

- Primary key `id`
- Unique `delivery_id` (manual submissions receive generated IDs)
- Repository full name, PR number/title/URL, and head SHA
- Optional per-review comment-posting override
- Status (`PENDING`, `IN_PROGRESS`, `COMPLETED`, `FAILED`)
- Overall summary and failure message
- Creation and completion timestamps

### `pr_review_findings`

`ReviewFindingEntity` stores zero or more findings linked to a review:

- Primary key `id`; required foreign key `review_id`
- File path and optional line number
- Severity, category, and comment
- Optional suggested fix and generated test source

Hibernate is configured with `ddl-auto: update` for the local prototype. Use versioned migrations and an explicit schema strategy before a shared or production deployment.

## 7. Static-analysis rules

The current Java AST analyzer reports:

| Rule | Current behavior |
|---|---|
| `SPRING_FIELD_INJECTION` | Flags `@Autowired` or `@Inject` on a field |
| `SPRING_TRANSACTIONAL_VISIBILITY` | Flags `@Transactional` on a non-public method |
| `SRP_HIGH_DEPENDENCY_COUNT` | Flags a primary class with more than 8 declared fields |
| `HIGH_CYCLOMATIC_COMPLEXITY` | Flags a method with estimated complexity greater than 10 |
| `SYNTAX_ERROR` | Reports JavaParser syntax errors |
| `EMPTY_SOURCE` | Reports an empty source file |

The complexity metric counts selected AST decision constructs. These checks are heuristics, not a complete implementation of SOLID analysis or a substitute for a compiler/static-analysis suite.

## 8. Configuration and deployment assumptions

The following localhost addresses and port values describe local development only. The cloud profile requires its service URLs and `PORT` from the deployment environment and has no localhost fallbacks. The production dashboard build requires `API_BASE_URL`.

| Setting | Default/source | Purpose |
|---|---|---|
| `PORT` | Render-provided in cloud deployment | HTTP listener port |
| `DATABASE_URL` | Required in cloud profile | PostgreSQL JDBC connection string |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | Required in cloud profile | Database authentication |
| `MCP_SERVER_URL` | Required in cloud profile | MCP service HTTPS base URL |
| `CORS_ALLOWED_ORIGINS` | Required in cloud profile | Dashboard browser origin(s), comma-separated |
| `API_BASE_URL` | Required for production dashboard build | Orchestrator HTTPS `/api/reviews` endpoint |
| `GITHUB_TOKEN` | Optional environment variable | Authenticated GitHub API access and optional comment posting |
| `GITHUB_WEBHOOK_SECRET` | Empty by default | Required for valid signed webhooks |
| `GOOGLE_API_KEY` | Required for default cloud provider | Gemini Developer API authentication |
| `GOOGLE_MODEL` | `gemini-3.5-flash-lite` | Google GenAI chat model |
| `SPRING_AI_MODEL_CHAT` | `google-genai` in cloud profile | Selects `google-genai` or `anthropic` |
| `ANTHROPIC_API_KEY` | Required when selecting `anthropic` | Anthropic authentication |

Local development uses PostgreSQL at `localhost:5432`, Ollama at `localhost:11434`, dashboard port `4200`, orchestrator port `8080`, and MCP port `8081`. The Spring AI MCP client request timeout is configured as 60 seconds; its initialization also requires the MCP service to be reachable during orchestrator startup. This is separate from the model's HTTP request behavior.

## 9. Security, privacy, and operational considerations

- Never commit real GitHub tokens, webhook secrets, or model-provider keys.
- Webhook signatures are verified using HMAC-SHA256 and constant-time byte comparison.
- GitHub API calls include an explicit User-Agent and GitHub API version header.
- A GitHub token should be fine-grained and limited to the required repositories and permissions.
- Local profile sends model prompts to the configured Ollama endpoint. Cloud profile sends PR-derived prompt content to Google Gemini by default, or Anthropic when selected; confirm data-handling approval first.
- The application has no authentication/authorization layer. A deployed HTTPS endpoint and CORS policy do not make it safe for untrusted users.
- Local database credentials in Compose are development-only.
- Comment posting mutates GitHub PR discussions and is disabled by default.
- Review data includes source-derived findings and may include generated code; apply the same retention/access controls as the source repository.
- A posting failure occurs within the review processing path and can change the stored run to `FAILED` after findings were already saved. Check the persisted findings and logs when a failed run has partial data.
- The current system has no retry queue, stale-run recovery process, production health endpoint, database migration system, or bounded model concurrency policy.

## 10. Acceptance and validation

The repository includes focused Java tests and Angular tests. Run them with:

```powershell
.\gradlew.bat test
Set-Location .\review-dashboard-ui
npm ci
npm test
```

For a production dashboard build, set `API_BASE_URL` to the deployed orchestrator's HTTPS `/api/reviews` URL and run `npm run build:production`. Runtime validation requires PostgreSQL, the MCP server, the configured model provider, and the orchestrator to be available. Follow [LOCAL-DEVELOPMENT.md](LOCAL-DEVELOPMENT.md) for local validation and [SETUP.md](SETUP.md) / [RUNBOOK.md](RUNBOOK.md) for cloud deployment.

## 11. Known limitations and next design steps

- Add authentication/authorization before any shared-network deployment.
- Introduce versioned database migrations and a retention policy.
- Configure model request timeouts, concurrency/backpressure, retry policy, and stale-review recovery.
- Add health/readiness endpoints and production observability.
- Paginate all GitHub file results beyond the current per-request limit.
- Compile and execute generated test drafts in an isolated CI environment before treating them as validated tests.
- Add integration tests for webhook ingestion, GitHub API failures, model timeouts, and persistence failure paths.
