# Production Deployment Setup

This guide deploys the services defined by the repository-root `render.yaml` Blueprint. The production dashboard and backend use HTTPS service URLs and required environment configuration; local addresses are not used as production fallbacks.

> **Before deployment:** This application has no user authentication or authorization. Deploy only for controlled evaluation with public, non-sensitive repositories. Do not treat it as a production service for untrusted users until the security and reliability gaps in [ARCHITECTURE.md](ARCHITECTURE.md#operational-and-security-gaps) are addressed.

## 1. Prerequisites

- The repository is pushed to GitHub on the deployment branch (the Blueprint defaults to `main`).
- A Render account can access the repository.
- A PostgreSQL provider/database is available. The Blueprint does not create PostgreSQL; Render's free database retention may be limited, so use a provider and plan appropriate for the data-retention requirements.
- A Google AI Studio API key is available. Anthropic can be used instead by changing the model provider setting.
- GitHub credentials are prepared and scoped to the intended repositories.

## 2. Create the Render Blueprint

1. For a fresh deployment, choose **New + → Blueprint** and connect this repository. If the orchestrator or MCP service already exists, do not create a duplicate; configure the existing service with the Blueprint values or create only the missing static site.
2. Select the branch containing `render.yaml` and create the Blueprint.
3. Enter the prompted secret values for the API service:
   - `DATABASE_URL`: JDBC URL such as `jdbc:postgresql://<host>:5432/<database>` (include TLS options required by your provider).
   - `DATABASE_USERNAME` and `DATABASE_PASSWORD`: credentials for that same database.
   - `GOOGLE_API_KEY`: Google AI Studio / Gemini API key.
   - `GITHUB_TOKEN`: least-privilege token with read access to the target repositories. Add write scope only if you intend to post PR comments.
   - `GITHUB_WEBHOOK_SECRET`: long random value shared with the GitHub webhook configuration.
4. Keep `GUARDRAIL_GITHUB_POSTCOMMENTS=false` unless comment posting is explicitly intended.

In the Blueprint, `sync: false` means Render prompts for a value in the dashboard. It does not configure the secret to the literal value `"false"`.

The Blueprint wires:

- `MCP_SERVER_URL` to the MCP service's HTTPS host.
- `API_BASE_URL` to the orchestrator's HTTPS `/api/reviews` endpoint.
- `CORS_ALLOWED_ORIGINS` to the Blueprint dashboard's Render hostname.
- The cloud Spring profile to Google Gemini by default (`gemini-3.5-flash-lite`).

Render's assigned service URL must match the dashboard's allowed origin. If you manually create a static site with another service name or use a custom domain, change the API service's `CORS_ALLOWED_ORIGINS` to that exact origin (scheme and host, no trailing slash) and redeploy the API.

## 3. Confirm deployment environment

On the **orchestrator** service, verify:

| Variable | Expected value |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `cloud` |
| `SPRING_AI_MODEL_CHAT` | `google-genai` (or `anthropic` if deliberately selected) |
| `GOOGLE_MODEL` | `gemini-3.5-flash-lite` unless a supported alternative is selected |
| `DATABASE_URL` | Valid JDBC URL to the provisioned PostgreSQL database |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | Credentials for that database |
| `GOOGLE_API_KEY` | Required when using `google-genai` |
| `GITHUB_TOKEN` | Optional for public PR reads; recommended for rate limits/access |
| `GITHUB_WEBHOOK_SECRET` | Required for signed webhook requests |
| `MCP_SERVER_URL` | Reachable HTTPS base URL for the MCP Render service |
| `CORS_ALLOWED_ORIGINS` | Exact deployed frontend origin; comma-separated origins are supported |
| `GUARDRAIL_GITHUB_POSTCOMMENTS` | `false` unless comment posting is authorized |

On the **static site**, confirm:

| Setting | Value |
|---|---|
| Root directory | `review-dashboard-ui` |
| Build command | `npm ci && npm run build:production` |
| Publish directory | `dist/review-dashboard-ui/browser` |
| `API_BASE_URL` | `https://<orchestrator-host>/api/reviews` |

The production frontend build fails if `API_BASE_URL` is unset, is not HTTPS, or points to a loopback host. It does not embed a localhost fallback.

## 4. Deploy in dependency order

The cloud profile disables eager MCP initialization, allowing the orchestrator to bind its web port independently of the MCP startup handshake. MCP must still respond to review-time tool calls.

1. Deploy the MCP service. Wait for Render to show it is live and its logs show the Spring application started.
2. Deploy the orchestrator. Confirm startup completes and Render detects its configured `PORT`.
3. Deploy the static site. Confirm the production build succeeds and the generated runtime configuration points at the deployed orchestrator. If a previous deployment still calls localhost, verify the Render build command and `API_BASE_URL`, then trigger a fresh deploy.

The cloud profile's 60-second MCP request timeout applies when a review invokes MCP tools. On a free plan, a sleeping MCP service can delay those first calls; see [the runbook startup troubleshooting](RUNBOOK.md#orchestrator-fails-during-startup) if MCP requests fail.

## 5. Configure optional GitHub webhook

The direct dashboard flow does not require a GitHub webhook. To enable automatic PR event intake:

1. In the GitHub repository, create a webhook targeting `https://<orchestrator-host>/api/webhooks/github`.
2. Set content type to `application/json`.
3. Subscribe to `pull_request`.
4. Enter the same `GITHUB_WEBHOOK_SECRET` configured on the orchestrator.
5. Select the intended actions (`opened`, `synchronize`, and `reopened` are handled).

## 6. Smoke test

1. Open the dashboard using its HTTPS Render URL.
2. In browser developer tools, confirm review requests go to the deployed orchestrator, not localhost.
3. Submit a public, non-sensitive GitHub PR URL.
4. Confirm the response is accepted and the dashboard transitions through `PENDING` / `IN_PROGRESS` to `COMPLETED` or `FAILED`.
5. Confirm the review and findings are persisted in the configured PostgreSQL database.
6. If the browser reports a CORS error, set `CORS_ALLOWED_ORIGINS` to the exact UI origin and redeploy the orchestrator.

Free instances can sleep while idle. The first request may take longer while services wake up. This project has no dedicated health endpoint, durable work queue, or stale-review recovery, so verify both Render service logs and the persisted review state.

For ongoing operations, deployment troubleshooting, environment variable definitions, and limitations, see [RUNBOOK.md](RUNBOOK.md).
