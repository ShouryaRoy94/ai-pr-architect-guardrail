# Operations Runbook

This runbook covers local development and diagnosis. The current application is not hardened for public production deployment.

## Start-up order

1. Start PostgreSQL:
   ```powershell
   docker compose up -d postgres
   docker compose ps
   ```
2. Start Ollama and confirm the configured model is available, or prepare the cloud profile.
3. Start the MCP server on port `8081`.
4. Start the orchestrator on port `8080`.
5. Start the Angular dashboard on port `4200`.

Start the MCP server before the orchestrator because the MCP client connects during orchestrator startup.

See [SETUP.md](SETUP.md) for full clean-machine instructions.

## Review lifecycle

| Status | Meaning |
|---|---|
| `PENDING` | Accepted and awaiting processing |
| `IN_PROGRESS` | GitHub fetch, MCP inspection, or model review is underway |
| `COMPLETED` | Summary and findings were persisted |
| `FAILED` | Processing failed; inspect `errorMessage` and service logs |

Long `IN_PROGRESS` periods are possible with local model inference. The 14B model may take several minutes on CPU, and initial model loading adds latency. The UI polling interval does not control or accelerate backend work.

## Useful checks

### Container and database

```powershell
docker compose ps
docker exec guardrail-postgres pg_isready -U guardrail -d pr_guardrail
docker exec guardrail-postgres psql -U guardrail -d pr_guardrail -c "SELECT id, repo_full_name, pr_number, status, error_message, created_at, completed_at FROM pr_reviews ORDER BY id DESC LIMIT 10;"
```

### Ollama

```powershell
ollama list
ollama ps
Invoke-RestMethod http://localhost:11434/api/tags
```

If a test prompt takes a long time, check CPU/RAM/GPU usage and the Ollama process output. Local inference time depends heavily on model size, quantization, available memory, hardware acceleration, and prompt size.

### HTTP API

```powershell
Invoke-RestMethod -Uri "http://localhost:8080/api/reviews"
Invoke-RestMethod -Uri "http://localhost:8080/api/reviews/<review-id>"
```

The current application does not expose a dedicated health/readiness endpoint. A successful response from the API routes is a stronger check than merely seeing a port open.

## Common failures

### Review returns `FAILED` before model review

- Confirm the PR URL is HTTPS and uses `github.com`.
- Confirm the repository and PR are accessible to the configured GitHub token.
- Check GitHub rate-limit/permission errors in orchestrator logs.
- Verify the PR still exists and is not from an inaccessible private repository.

### Review remains `IN_PROGRESS`

- Query the review record and inspect orchestrator logs.
- Confirm Ollama is responding and the configured model is loaded, or verify cloud credentials/provider availability.
- Check whether the MCP server is reachable on port `8081`.
- Local generation can be slow. The current application has no explicit Ollama request timeout or stale-review recovery. A process restart interrupts in-flight jobs and can leave their persisted statuses stale; understand this before restarting.

### Orchestrator fails while starting

- Ensure PostgreSQL is healthy.
- Start the MCP service first and confirm it is listening on `8081`.
- Verify the selected model profile and required API key.
- Inspect the first startup exception in the orchestrator logs rather than repeatedly restarting.

### GitHub webhook returns `401`

- Ensure `GITHUB_WEBHOOK_SECRET` is set in the orchestrator process environment.
- Confirm the webhook is configured with the exact same secret.
- Verify `X-Hub-Signature-256` is present and the webhook body has not been modified by a proxy.

### GitHub comment posting fails

- Comment posting is disabled by default.
- If enabled, verify the token has the required write permission for issue/PR comments.
- Use `postComments: false` to disable posting for a specific direct submission.
- The review processing path also records comment-posting errors; findings may have been persisted before a run becomes `FAILED`.

### Dashboard cannot reach the API

- Confirm the orchestrator is listening on port `8080`.
- The local dashboard defaults to `http://localhost:8080/api/reviews`; deployed builds use `API_BASE_URL`.
- Set the orchestrator's `CORS_ALLOWED_ORIGINS` to the exact dashboard origin, without a trailing slash.
- Confirm `MCP_SERVER_URL` points to the MCP service and that both Render services are awake.

## Render Blueprint

The repository root's `render.yaml` defines free-tier Docker services for the MCP server and orchestrator, plus a static Angular site. The blueprint does not create a database: provide a persistent PostgreSQL service and set `DATABASE_URL` to a JDBC URL (`jdbc:postgresql://...`), along with `DATABASE_USERNAME` and `DATABASE_PASSWORD`. A free Render PostgreSQL instance may expire; confirm the selected provider's retention limits before using it for data you need to keep.

When creating the Blueprint, enter `GOOGLE_API_KEY` and the GitHub values in Render's environment settings. `sync: false` in the Blueprint means Render prompts for the value; it does not set the secret to the string `false`. The cloud profile selects Google Gemini by default and requires `MCP_SERVER_URL` and `CORS_ALLOWED_ORIGINS` to be set explicitly; it has no localhost fallbacks. To use Anthropic instead, add `ANTHROPIC_API_KEY` and set `SPRING_AI_MODEL_CHAT=anthropic` on the API service. `API_BASE_URL` is wired to the orchestrator service URL, and the production frontend build fails if it is missing. The Blueprint currently names the dashboard `ai-pr-architect-guardrail-ui` and sets `CORS_ALLOWED_ORIGINS` to `https://ai-pr-architect-guardrail-ui.onrender.com`; if Render assigns a different hostname (or you create a static site manually with another name), update the API service's CORS value and redeploy it. Multiple origins can be comma-separated, for example `https://ai-pr-architect-guardrail-ui.onrender.com,http://localhost:4200`; use only deployed HTTPS origins in production.

These public services do not add authentication. Use only public, non-sensitive test PRs; keep GitHub comment posting disabled unless you explicitly intend to grant write access. Free web services can sleep when idle, so the first review may take longer while services wake up.

## Configuration and secrets

Configuration is read from environment variables and Spring YAML profiles. A plain `.env` file is not automatically loaded by Spring Boot.

| Variable / setting | Used for |
|---|---|
| `GITHUB_TOKEN` | GitHub REST API authentication and optional comment posting |
| `GITHUB_WEBHOOK_SECRET` | HMAC verification for GitHub webhooks |
| `GOOGLE_API_KEY` | Default Gemini cloud provider |
| `GOOGLE_MODEL` | Gemini model; defaults to `gemini-2.5-flash` |
| `SPRING_AI_MODEL_CHAT` | Cloud provider selection; defaults to `google-genai` |
| `ANTHROPIC_API_KEY` | Required only when selecting Anthropic |
| `PORT` | Required cloud-profile HTTP port; provided by Render |
| `DATABASE_URL` | Required cloud-profile JDBC URL |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | Required cloud-profile database credentials |
| `MCP_SERVER_URL` | Required cloud-profile MCP service URL |
| `CORS_ALLOWED_ORIGINS` | Required browser origins; comma-separated list supported |
| `API_BASE_URL` | Required production dashboard API URL; set for the static-site build |
| `GUARDRAIL_GITHUB_POSTCOMMENTS` | Server-wide default for comment posting |
| `spring.profiles.active=local` | Ollama profile; local is the default |
| `spring.profiles.active=cloud` | Gemini by default; provider can be selected with `SPRING_AI_MODEL_CHAT` |

Never paste credentials into source files, screenshots, issue trackers, or committed documentation. Before pushing, inspect `.env.example` and ensure it contains placeholders only. Rotate any real credential that may have been exposed.

## Stop and data retention

Stop Gradle/npm processes with `Ctrl+C`. Stop containers while preserving data:

```powershell
docker compose down
```

`docker compose down -v` deletes named volumes and permanently removes local database data. Use it only when that deletion is intended.

## Before any shared or production deployment

- Add authentication, authorization, and repository-level access controls.
- Restrict network exposure and configure HTTPS.
- Replace default database credentials and use a managed secrets mechanism.
- Add schema migrations, backup/restore procedures, and retention controls.
- Add Ollama/model request timeouts, bounded concurrency, queue/backpressure, retry policy, and stale-run recovery.
- Add health/readiness endpoints, metrics, tracing, and centralized log retention.
- Review model data handling and GitHub token permissions.
- Validate generated tests in isolated CI; do not treat syntax validation as test execution.
- Enable GitHub comments only after explicit authorization and permission review.
