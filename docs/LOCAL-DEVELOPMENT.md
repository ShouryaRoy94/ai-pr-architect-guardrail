# Local Development Guide

This guide covers a fresh checkout on Windows PowerShell, with notes for macOS/Linux. It starts the database, MCP server, orchestrator, and Angular dashboard for local development. For cloud deployment, follow [SETUP.md](SETUP.md).

## 1. Prerequisites

Install and verify:

| Prerequisite | Version / purpose |
|---|---|
| Git | Clone the repository |
| JDK | Java 21; required by the Gradle toolchain |
| Docker Desktop or Docker Engine | Docker Compose for PostgreSQL (Redis is optional) |
| Node.js and npm | Node.js 20.11+ recommended for Angular 19 |
| Ollama **or** Google Gemini API access | Local model inference or cloud profile |
| GitHub token (recommended) | Authenticated API rate limits and access to private repositories |

The Gradle wrapper is committed, so a separate Gradle installation is not required.

Check versions:

```powershell
java -version
docker --version
docker compose version
node --version
npm --version
```

## 2. Clone and configure

```powershell
git clone https://github.com/<account>/ai-pr-architect-guardrail.git
Set-Location .\ai-pr-architect-guardrail
```

Replace `<account>` with the GitHub owner and repository URL after the project has been published.

The application reads configuration from environment variables; Spring Boot does **not** automatically load `.env` files. Set variables in the same terminal from which you start the relevant service. Never commit real tokens or secrets.

### GitHub API access

Public PRs may be readable without a token, subject to GitHub's unauthenticated rate limits. Set a token for more reliable access and private repositories:

```powershell
$env:GITHUB_TOKEN = "<your-fine-grained-token>"
```

Grant only the repository permissions required for the repositories you will review. Reading PR metadata/files requires pull-request read access. Posting comments additionally requires an appropriate issues or pull-requests write permission.

### Webhook signing secret

Only required if you use the GitHub webhook endpoint. Choose a long, unique secret and configure the **same value** in the GitHub webhook settings and in the orchestrator process:

```powershell
$env:GITHUB_WEBHOOK_SECRET = "<your-random-webhook-secret>"
```

Webhook requests are rejected when the secret is unset or the signature is invalid. The direct PR URL submission endpoint does not use this webhook secret.

### Optional GitHub comments

Comments are disabled by default. To enable the server-wide setting for one process:

```powershell
$env:GUARDRAIL_GITHUB_POSTCOMMENTS = "true"
```

The dashboard can also submit a per-review `postComments` override. Do not enable either option without a token that has write permission; comment publication changes the GitHub PR.

## 3. Start PostgreSQL

From the project root:

```powershell
docker compose up -d postgres
docker compose ps
```

The default local database configuration expects PostgreSQL at `localhost:5432` with database `pr_guardrail`, user `guardrail`, and password `guardrail_local_pwd`. These values are for local development only. Change the Compose and Spring datasource configuration before using the stack outside a trusted local environment.

Redis is also defined in Compose, but the current application does not connect to it. Start it only if you are experimenting with the reserved infrastructure:

```powershell
docker compose up -d redis
```

## 4. Choose an AI profile

### Option A: Local Ollama (default)

Install Ollama using its official installer, ensure its service is running, and pull the configured model:

```powershell
ollama pull qwen2.5-coder:14b
ollama list
Invoke-RestMethod http://localhost:11434/api/tags
```

Local model inference avoids sending review prompts to a hosted model, but GitHub API requests still go to GitHub. The 14B model can be slow on CPU-only machines, and the first request can take longer while the model loads. Wait for the model request to finish before submitting many PRs.

The default profile is `local`; no profile argument is needed when starting the orchestrator.

### Option B: Google Gemini cloud profile (default)

Set the API key in the terminal that will start the orchestrator:

```powershell
$env:GOOGLE_API_KEY = "<your-google-ai-studio-api-key>"
$env:PORT = "8080"
$env:DATABASE_URL = "jdbc:postgresql://localhost:5432/pr_guardrail"
$env:DATABASE_USERNAME = "guardrail"
$env:DATABASE_PASSWORD = "local-development-password"
$env:MCP_SERVER_URL = "http://localhost:8081"
$env:CORS_ALLOWED_ORIGINS = "http://localhost:4200"
```

These database, MCP, and CORS values are only for running the cloud model profile against local services. The cloud profile requires `PORT`, `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `MCP_SERVER_URL`, and `CORS_ALLOWED_ORIGINS`; it does not fall back to localhost. Render supplies production values through the Blueprint. The cloud profile uses Gemini `gemini-3.5-flash-lite` by default. Override the model with `GOOGLE_MODEL` if needed. The cloud profile sends PR-derived prompt content to the configured model provider; use it only when your organization's data-handling rules permit this.

To select Anthropic instead, set both its API key and the chat provider before starting the cloud profile:

```powershell
$env:ANTHROPIC_API_KEY = "<your-anthropic-api-key>"
$env:SPRING_AI_MODEL_CHAT = "anthropic"
```

## 5. Start the services

Use separate terminals, all opened at the repository root.

### Terminal 1: MCP code inspector

Start this first because the orchestrator connects to it at startup:

```powershell
.\gradlew.bat :mcp-code-inspector-server:bootRun
```

Wait for Spring Boot to report that the service started on port `8081`.

### Terminal 2: PR review orchestrator (local profile)

```powershell
.\gradlew.bat :pr-review-orchestrator:bootRun
```

The orchestrator uses port `8080`, connects to PostgreSQL on `5432`, MCP on `8081`, and (for local inference) Ollama on `11434`.

### Terminal 2 alternative: cloud profile

After setting `GOOGLE_API_KEY` in this terminal (or configuring Anthropic as described above):

```powershell
.\gradlew.bat :pr-review-orchestrator:bootRun --args="--spring.profiles.active=cloud"
```

The MCP code inspector remains required in either model profile.

### Terminal 3: Angular dashboard

```powershell
Set-Location .\review-dashboard-ui
npm ci
npm start
```

Open <http://localhost:4200>. In development, Angular proxies `/api` requests to the orchestrator at `http://localhost:8080`.

## 6. Build and test

From the repository root:

```powershell
.\gradlew.bat test
```

For the Angular app:

```powershell
Set-Location .\review-dashboard-ui
npm ci
npm test
```

The production build requires `API_BASE_URL`. Set it to the deployed orchestrator's HTTPS `/api/reviews` URL and run:

```powershell
$env:API_BASE_URL = "https://<orchestrator-service>.onrender.com/api/reviews"
npm run build:production
```

The production build fails if `API_BASE_URL` is unset, is not HTTPS, or points to a loopback host, preventing a localhost URL from being embedded in the deployed dashboard. The Render Blueprint sets this variable for the static site automatically.

The Angular test script uses ChromeHeadless through Karma and requires a compatible Chrome/Chromium installation.

## 7. Submit a first review

Paste a public GitHub PR URL into the dashboard and select **Submit PR**. The status should progress from `PENDING` to `IN_PROGRESS`, then `COMPLETED` or `FAILED`. Model inference is asynchronous and can take several minutes.

The same flow can be started with PowerShell:

```powershell
$body = @{
  prUrl = "https://github.com/spring-projects/spring-petclinic/pull/2681"
  postComments = $false
} | ConvertTo-Json

Invoke-RestMethod `
  -Method Post `
  -Uri "http://localhost:8080/api/reviews" `
  -ContentType "application/json" `
  -Body $body
```

The endpoint returns `202 Accepted` with a review ID and current status. Query the run with:

```powershell
Invoke-RestMethod -Uri "http://localhost:8080/api/reviews"
Invoke-RestMethod -Uri "http://localhost:8080/api/reviews/<review-id>"
```

## 8. Optional: configure GitHub webhooks

1. Set `GITHUB_WEBHOOK_SECRET` in the orchestrator process environment.
2. Configure a GitHub repository webhook to the reachable URL for `/api/webhooks/github`.
3. Use `application/json` and subscribe to the `pull_request` event.
4. Ensure the webhook secret matches the orchestrator value.
5. For local development, expose the service only through a trusted development tunnel. Do not expose the unauthenticated application directly to the public internet.

The webhook handler accepts `opened`, `synchronize`, and `reopened` pull-request actions. It validates `X-Hub-Signature-256` and deduplicates deliveries using `X-GitHub-Delivery`.

## 9. Stop services and preserve data

Stop each Gradle and npm process with `Ctrl+C`. Stop Compose containers from the project root:

```powershell
docker compose down
```

This keeps named database volumes. **Do not** use `docker compose down -v` unless you intend to permanently delete the local PostgreSQL and Redis data.

## 10. Clean-clone checklist

- JDK 21 and Docker Compose are installed.
- PostgreSQL is healthy on port `5432`.
- Ollama is responding with the configured model, or the cloud profile has a valid API key.
- MCP server starts before the orchestrator.
- Orchestrator starts with the intended profile and GitHub credentials.
- Angular dashboard opens on port `4200`.
- `.env.example` contains placeholders only; no real token or secret is committed.
- Local-only database credentials are not reused in a shared or production environment.
