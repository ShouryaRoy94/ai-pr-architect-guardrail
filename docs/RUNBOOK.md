# Production Operations Runbook

This runbook covers the Render deployment represented by the root `render.yaml` Blueprint. This is a deployed prototype, not a production-hardened service: there is no user authentication or authorization, and public endpoints can consume GitHub/model quotas. Use controlled evaluation repositories only.

## Production topology

- **Static dashboard:** Render static site, served over HTTPS.
- **Orchestrator API:** Render Java web service, reads/writes review state in externally provisioned PostgreSQL, calls GitHub and the configured cloud model provider.
- **MCP code inspector:** Separate Render Java web service reached by the orchestrator using Streamable HTTP.
- **PostgreSQL:** Provisioned outside the Blueprint (for example, a managed PostgreSQL provider); the operator owns retention, backups, and access controls.
- **Model provider:** Google Gemini by default; Anthropic is selectable.

See [ARCHITECTURE.md](ARCHITECTURE.md) for diagrams and trust boundaries, and [SETUP.md](SETUP.md) for deployment steps. Local-only commands and localhost URLs are in [LOCAL-DEVELOPMENT.md](LOCAL-DEVELOPMENT.md).

## Deployment configuration

### Orchestrator service

Confirm these environment variables in Render:

| Variable | Requirement |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `cloud` |
| `PORT` | Render-provided web service port |
| `DATABASE_URL` | PostgreSQL JDBC URL (`jdbc:postgresql://...`) |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | Credentials for that database |
| `MCP_SERVER_URL` | HTTPS base URL for the MCP Render service |
| `CORS_ALLOWED_ORIGINS` | Exact dashboard origin(s); comma-separated values supported |
| `SPRING_AI_MODEL_CHAT` | `google-genai` by default; use `anthropic` only with its key |
| `GOOGLE_API_KEY` | Required for Gemini |
| `GOOGLE_MODEL` | Defaults to `gemini-3.5-flash-lite` |
| `GITHUB_TOKEN` | Recommended for GitHub API rate limits and private repository access |
| `GITHUB_WEBHOOK_SECRET` | Required for signed webhook requests |
| `GUARDRAIL_GITHUB_POSTCOMMENTS` | Keep `false` unless comment posting is authorized |

### Static dashboard

The Render Blueprint uses root directory `review-dashboard-ui`, build command `npm ci && npm run build:production`, and publish directory `dist/review-dashboard-ui/browser`. It injects `API_BASE_URL` from the orchestrator service URL. The production build fails if `API_BASE_URL` is missing, is not HTTPS, or points to a loopback host; it emits no localhost fallback.

### Secret handling

In `render.yaml`, `sync: false` asks Render to prompt for an environment-specific value. It does not set the value to the literal string `"false"`. Enter secrets in Render's environment UI and never commit them.

The Blueprint's default CORS origin is `https://ai-pr-architect-guardrail-ui.onrender.com`. If the actual static-site host or custom domain differs, update `CORS_ALLOWED_ORIGINS` on the orchestrator to the exact origin (scheme + host, no trailing slash) and redeploy. For example:

```text
https://your-dashboard.onrender.com
```

Comma-separated additional origins are supported, for example:

```text
https://your-dashboard.onrender.com,https://preview.example.com
```

Only add origins that should be allowed to make browser requests. CORS is not authentication.

## Deploy and startup order

1. Ensure the MCP service is deployed first. Wait until Render shows it is live and its application logs confirm Spring started.
2. Deploy or restart the orchestrator only after the MCP endpoint is available.
3. Deploy the Angular static site.
4. Confirm service URLs, required environment variables, and CORS origin.
5. Submit a public, non-sensitive PR as a smoke test. Keep comment posting disabled.

The cloud profile sets `spring.ai.mcp.client.initialized=false`, so the orchestrator does not wait for the MCP handshake before binding the Render `PORT`. If Render still reports **“No open ports detected”**, inspect the first startup exception; check required environment variables and database connectivity before assuming it is MCP-related.

## Smoke checks

There is no dedicated health/readiness endpoint yet. A successful response from an application API route is more useful than a port-open check alone.

From PowerShell, check that the orchestrator responds:

```powershell
$apiBase = "https://<orchestrator-host>.onrender.com"
Invoke-RestMethod -Uri "$apiBase/api/reviews"
```

An empty array is a valid response when no reviews exist. An HTTP error still confirms an HTTP server may be responding, but investigate the status and service logs.

For browser/CORS issues:

1. Confirm `API_BASE_URL` in the static service targets `https://<orchestrator-host>.onrender.com/api/reviews`.
2. Confirm `CORS_ALLOWED_ORIGINS` exactly matches the dashboard origin, including `https://` and excluding any path or trailing slash.
3. In browser developer tools, inspect the failed request's `Origin`, URL, and preflight response.
4. Redeploy/restart the orchestrator after changing its environment.

For a review that does not complete:

1. Inspect the returned review ID and poll `GET /api/reviews/{id}`.
2. Read the persisted status and `errorMessage`.
3. Check orchestrator logs for GitHub, MCP, database, or model-provider failures.
4. Confirm the MCP service is reachable and the provider key has quota/access.
5. Check the PostgreSQL provider's connection limits, TLS requirements, and availability.

## Incident diagnosis

### Orchestrator fails to start / Render detects no port

- Confirm `PORT` exists in the Render service environment (Render normally injects it).
- Confirm required cloud-profile values are present: `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `MCP_SERVER_URL`, and `CORS_ALLOWED_ORIGINS`.
- If the deepest cause is an MCP timeout during review processing, verify the MCP service is live and `MCP_SERVER_URL` is its HTTPS base host. Spring AI uses the Streamable HTTP endpoint `/mcp` by default; the configured request timeout is 60 seconds.
- Wait for a sleeping MCP service to wake, then retry the review. The cloud profile disables eager MCP initialization at startup; local development retains eager initialization.
- If MCP is live and the failure persists, capture the first `ERROR` / `Application run failed` lines as well as the final `Caused by` lines. A stack-trace tail alone may not include the top-level bean or connection failure.
- If the exception names the datasource instead, verify that `DATABASE_URL` is a JDBC URL, credentials match, and the database accepts TLS/network connections from Render.

### Review ends in `FAILED`

- Inspect the persisted `errorMessage` and orchestrator logs.
- Check that the submitted URL is an accessible GitHub pull request.
- Verify GitHub token permissions and rate limits.
- Verify the selected model key/provider and current quota.
- Check MCP logs if source inspection or test-syntax validation failed.

### Review remains `IN_PROGRESS`

The worker performs review asynchronously, but there is no durable work queue or stale-run recovery. Check service restarts and logs before retrying. Do not assume a process restart will resume an in-flight review.

### GitHub webhook returns `401`

- Confirm the webhook uses the same `GITHUB_WEBHOOK_SECRET` as the orchestrator.
- Ensure `X-Hub-Signature-256` is present and the request body is not rewritten by a proxy.
- Direct dashboard submission does not use the webhook secret.

### GitHub comment posting fails

Comment posting mutates GitHub and is disabled by default. If explicitly enabled, check the token has write permission to create PR issue comments. A posting failure can occur after findings were persisted, so inspect the stored record before retrying.

## Data retention, security, and limitations

- No application authentication, authorization, tenant isolation, or rate limiting is implemented. Do not use this deployment for untrusted or public users.
- CORS does not protect API routes from scripts, command-line clients, or server-to-server requests.
- PR source code and diffs are sent to Gemini by default (or Anthropic when selected); apply organizational data-handling rules.
- The database uses Hibernate `ddl-auto: update`. Use versioned migrations and test restore procedures before production use.
- Configure database backups, retention, access restrictions, and credential rotation with the chosen provider.
- Free hosting may sleep when idle and can delay both API and MCP cold starts. Database free-tier retention/availability is provider-specific.
- Generated test drafts are not compiled or executed by the review workflow. Model findings require human review.
- There is no dedicated health endpoint, metrics/tracing, centralized log retention, durable queue, bounded review concurrency, retry policy, or stale-review recovery.

## Local development

For localhost ports, Docker Compose, Ollama commands, and local smoke tests, use [LOCAL-DEVELOPMENT.md](LOCAL-DEVELOPMENT.md). Do not carry those local URLs or credentials into the cloud profile.
