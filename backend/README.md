# Project Memory backend

This is one Spring Boot 4.1.1 application compiled for Java 21. It exposes public health/account routes plus authenticated project, membership, PDF document, semantic-search, and Ask APIs. PostgreSQL is required at startup so Flyway can apply migrations. Project, document, search, and Ask APIs enforce membership and roles in Java and PostgreSQL RLS. Background workers extract text from text-based PDFs and generate local embeddings for page-referenced chunks. Search returns evidence snippets; Ask generates evidence-cited answers through local Ollama. Use dummy details only; this local setup is not ready for real users.

## Prerequisites

- JDK 21 (the Maven wrapper downloads Maven on first use)
- Docker Desktop with its Linux engine running; the PG17 pgvector image is needed for V10+
- Internet access for the first Maven and PostgreSQL image downloads

Spring Boot 3.3.x has ended open source support, so this foundation uses the stable 4.1.1 release. The build targets Java 21; CI runs on JDK 21.

## Start PostgreSQL and Mailpit

If `infra/.env` does not already exist, create it from the blank example at the repository root in PowerShell:

```powershell
if (-not (Test-Path infra/.env)) { Copy-Item infra/.env.example infra/.env }
```

Edit `infra/.env` if its migration password is blank, and put a unique, nonempty local password after `PROJECT_MEMORY_DB_PASSWORD=`. **Keep its original value if the database volume already exists.** Add separate random 24+ character URL-safe values (letters, digits, `_`, or `-`) after `PROJECT_MEMORY_DB_RUNTIME_PASSWORD=` and `PROJECT_MEMORY_DB_WORKER_PASSWORD=`. The runtime login handles user requests; the worker login can invoke only narrow processing functions. All three values must differ. Existing `infra/.env` files need the new worker key added manually; do not replace the original passwords. Each key needs its own line; the file is ignored by Git. Do not reuse personal passwords. Start the database:

```powershell
docker compose --env-file infra/.env -f infra/compose.yaml up -d --wait
```

Compose binds PostgreSQL to `127.0.0.1:5433`, Mailpit SMTP to `127.0.0.1:1025`, and Mailpit's web inbox to `127.0.0.1:8025`. All are local-only. PostgreSQL retains its existing named volume and credentials. Mailpit captures emails locally and does **not** deliver them to recipients. To add only Mailpit without touching an already running PostgreSQL container, run `docker compose --env-file infra/.env -f infra/compose.yaml up -d --no-deps mailpit`.

## Run the API

From the repository root, load the password from the ignored local file without printing it or putting it in command history:

```powershell
cd backend
$entries = @{}
Get-Content ../infra/.env | Where-Object { $_ -match '^[A-Z0-9_]+=' } | ForEach-Object {
  $parts = $_ -split '=', 2
  $entries[$parts[0]] = $parts[1]
}
$env:PROJECT_MEMORY_DB_PASSWORD = $entries['PROJECT_MEMORY_DB_PASSWORD']
$env:PROJECT_MEMORY_DB_RUNTIME_PASSWORD = $entries['PROJECT_MEMORY_DB_RUNTIME_PASSWORD']
$env:PROJECT_MEMORY_DB_WORKER_PASSWORD = $entries['PROJECT_MEMORY_DB_WORKER_PASSWORD']
Remove-Variable entries
$env:SPRING_PROFILES_ACTIVE = 'local'
.\mvnw.cmd spring-boot:run
```

Open `http://127.0.0.1:8080/api/health` or use `Invoke-RestMethod http://127.0.0.1:8080/api/health` in another terminal. Stop the application with `Ctrl+C`. The `local` profile allows the exact browser origin `http://localhost:3000` to call auth and project/document routes with cookies; health remains a noncredentialed GET. No other origin is allowed, and the default profile adds no CORS permission. The API listens on loopback by default. For browser cookie tests, use `http://localhost:8080` rather than mixing `localhost` and `127.0.0.1`. `/projects` and nested real document routes use API data; Overview and the separate `/documents` route remain fictional previews.

## Try real projects locally

Start PostgreSQL, Mailpit, the backend, and the frontend. Register and verify a fictional `.test` account, then sign in at `http://localhost:3000/login`. Open `http://localhost:3000/projects`. Create a project: you become its first OWNER. Open the project to see details and members. To add a member, register and verify a second fictional account, then enter that account's email in the owner controls. Membership changes require that the owner's login was within the last 10 minutes; if the API returns `reauth_required`, sign out and sign in again. An OWNER can change roles or remove members; the last OWNER cannot be demoted or removed. MEMBER and VIEWER can read project details and the member list but cannot manage them. The browser obtains a session-bound CSRF token before each write, sends the HTTP-only session cookie automatically, and never reads it in JavaScript. A missing session gets `401`; a non-member gets `404` for private project IDs; a member without permission gets `403`.

The project API routes are `POST/GET /api/projects`, `GET/PATCH /api/projects/{id}`, `GET/POST /api/projects/{id}/members`, and `PATCH/DELETE /api/projects/{id}/members/{userId}`. The browser UI is the simplest way to exercise them because it handles cookies and CSRF. Project creation is limited to 10 per account per rolling hour; member changes to 30 per account per rolling hour. Limits are stored in PostgreSQL audit records, so they work across application instances. These limits do not replace reverse-proxy throttling or bot defenses.

V4 creates projects, memberships, audit events, RLS policies, and an unprivileged `project_memory_runtime` role; V5 adds a database-backed abuse counter. The existing bootstrap login remains the Flyway migration login and keeps its original password. The runtime password is created locally and never committed. The pooled application connection uses only the runtime login. Startup currently has access to both credentials so it can provision the runtime role and run Flyway; a production deployment should run migrations and role provisioning separately. Do not change either value in an existing `infra/.env` casually: the runtime role password is not automatically rotated. The database's named volume is never deleted by this setup.

## Try private PDF documents locally

Sign in with a **fictional** verified account, create a real project at `http://localhost:3000/projects`, then open that project and choose **Open real documents**. Select a fictional PDF no larger than 20 MiB. The browser sends multipart/form-data, the session cookie, and `X-CSRF-TOKEN`; the server rechecks membership and validates the PDF with PDFBox. OWNER and MEMBER can upload; VIEWER can list, inspect metadata, and download. Only OWNER sees Delete and the server requires a login within the last 10 minutes. The separate `/documents` demo never stores files.

The routes are `POST/GET /api/projects/{projectId}/documents`, `GET /api/projects/{projectId}/documents/{documentId}`, `GET .../{documentId}/download`, `POST .../{documentId}/processing/retry`, and `DELETE .../{documentId}`. A successful upload returns `201` with metadata and `PENDING` processing status but no storage key. The UI refreshes while processing; `READY` means page-local chunks exist, `NO_TEXT` means no extractable text, and `FAILED` means processing stopped. An eligible OWNER or MEMBER can retry `FAILED` processing, with CSRF protection. Delete returns `202`: the record and its chunks stop appearing immediately, and private-file purge may continue afterward. The browser is easiest for manual testing because it handles the session cookie and CSRF token. Never use confidential PDFs in this local setup.

The local storage default is `${user.home}/.project-memory/documents` on the backend machine, outside Next.js public directories. Set `PROJECT_MEMORY_DOCUMENT_STORAGE_DIR` to an explicit private, durable path for any nonlocal deployment. `PROJECT_MEMORY_DOCUMENT_MAX_SIZE` defaults to `20MB` at both Spring multipart and application stream checks; if you raise it, also raise `PROJECT_MEMORY_DOCUMENT_MAX_REQUEST_SIZE` above it (default `21MB`) and configure a reverse proxy limit. Uploaded originals use random storage keys; client filenames are display metadata only. Do not commit this storage directory or its contents.

Flyway V6 creates document metadata and RLS; V7 rotates failed purge attempts behind other pending files. The application writes validated bytes to a private temporary file, atomically renames it, then inserts metadata inside a PostgreSQL transaction. A rollback callback removes the file if the metadata transaction fails. Filesystem writes cannot join a PostgreSQL transaction: a sudden process crash can leave a private orphan, so production needs operator reconciliation. Deletion first commits a hidden `DELETION_PENDING` row, then removes the file; a scheduled job retries up to 50 pending files each minute and leaves a minimal tombstone on success. The planned 30-day active-store purge target is not yet backed by monitoring or a production service-level guarantee. Backups can retain earlier copies until their actual retention expires.

PDFBox 3.0.8 validates uploaded PDFs and extracts text page by page in background work. The chunk offsets count Unicode code points in each page's normalized text, not bytes or positions in the original PDF. The new semantic-search API retrieves authorized snippets from READY embeddings; there is no public bulk chunk-read or generated-answer API. Default processing limits are 200 pages, 2 million extracted code points, 2,000 chunks, 1,400 code points per chunk, 150 code points of overlap, and a 60-second cooperative deadline. Set `PROJECT_MEMORY_PROCESSING_MAX_PAGES`, `PROJECT_MEMORY_PROCESSING_MAX_CHARACTERS`, `PROJECT_MEMORY_PROCESSING_MAX_CHUNKS`, `PROJECT_MEMORY_PROCESSING_CHUNK_SIZE`, `PROJECT_MEMORY_PROCESSING_CHUNK_OVERLAP`, or `PROJECT_MEMORY_PROCESSING_DEADLINE_SECONDS` to adjust them within validated bounds. The deadline is checked between parser steps; it cannot forcibly interrupt a stuck PDFBox call. A separate parser process, hard timeouts, memory limits, Windows directory ACL review, per-project quotas, backup policy, and purge alerts remain needed before broad public exposure.

The worker claims one job per poll through a database lease lasting 90 seconds, renews it every 20 seconds until its deadline, and rejects results from an expired or replaced lease. Three automatic attempts are allowed. Recoverable failures wait 30 seconds and then two minutes; a third failure becomes `FAILED`. Invalid PDFs, output-limit violations, and deadline violations fail immediately. OWNER/MEMBER can request at most two manual retries, each after a five-minute cooldown from the previous failure. `NO_TEXT` is terminal for an unchanged PDF; OCR is outside V1. Flyway V8 creates the job and chunk tables and backfills already-active PDFs; V9 grants the separate worker login only the processing functions. The main application process still holds the worker credential, so stronger process isolation is a future deployment task.

## Try registration in Postman

Start the database and API as above. In Postman, make a new request with method `POST`, URL `http://127.0.0.1:8080/api/auth/register`, and header `Content-Type: application/json`. Choose **Body → raw → JSON** and send fictional details:

```json
{
  "email": "learner-demo-1@example.test",
  "password": "dummy-password-for-local-testing-123"
}
```

The response is `202 Accepted` with `{"status":"registration_received"}` and `Cache-Control: no-store`. A repeated email gets the same response; this reduces account enumeration. Invalid email or passwords shorter than 15 characters return a generic `400`. BCrypt silently truncates after 72 UTF-8 bytes, so the service rejects longer passwords rather than storing a misleading hash. The account remains unverified and cannot log in. Registration does not create an authenticated session. A successful request writes an unverified dummy row and hashed verification token to the existing local database volume; use a different fictional `.test` email if you want another row. Do not send a real password or personal email to this development API.

The flow is **HTTP JSON → `RegistrationController` → `RegistrationService` → PostgreSQL and SMTP**. The controller validates the request and checks a small per-process limit of 10 syntactically valid attempts per network address per 10 minutes. The service normalizes the email and hashes the password with BCrypt. The repository uses parameterized JDBC; the unique V2 index prevents duplicate accounts. The API never returns the password, hash, user ID, email, or raw token. A database or SMTP error returns a sanitized `503`.

## Verify a local dummy email

Open [Mailpit at http://127.0.0.1:8025](http://127.0.0.1:8025) after registration. Open the message for your `.test` address and follow its link to the Next.js `/verify-email` screen. URL fragments are not sent to the frontend server in HTTP requests. The screen POSTs the token and removes it from browser history. For an isolated API test in Postman, send `POST http://127.0.0.1:8080/api/auth/verify-email` with `Content-Type: application/json` and body `{"token":"<paste-token-here>"}`. Success returns `204 No Content`. Invalid, expired, revoked, and already-used tokens all return a generic `400`. Do not put real tokens in shell commands, screenshots, or logs.

If the message is unavailable, use Postman to send `POST http://127.0.0.1:8080/api/auth/resend-verification` with `Content-Type: application/json` and body `{"email":"learner-demo-1@example.test"}`. It returns `202` with `{"status":"verification_requested"}` whether the account is absent, verified, or within the five-minute resend cooldown. An SMTP outage returns the same sanitized `503` before any account lookup. Once eligible, an unverified account receives a new message and its older tokens are revoked. These three account endpoints share an in-memory limit of ten valid attempts per remote address per ten minutes. None creates a login session.

`VerificationTokenGenerator` makes 32 random bytes, URL-encodes them, and computes a SHA-256 hash. Flyway V3 stores only the hash, user ID, expiry, and use/revocation timestamps. `VerificationTokenRepository` uses parameterized JDBC and row locks; `EmailVerificationService` applies 30-minute expiry, one-use and resend rules; `VerificationEmailSender` sends through Spring Boot's `JavaMailSender`; `VerificationController` exposes the public POST endpoints; `VerificationMailSettings` validates SMTP/link settings. The new dependency `spring-boot-starter-mail` supplies the mail sender and SMTP implementation. `@Transactional` keeps database changes together; concurrent verification attempts serialize on the user row.

Registration inserts the user and token in one database transaction, then sends the email before committing. If SMTP rejects the message, both rows roll back and the API returns a sanitized `503`, so the caller can retry. A failed resend preserves the prior token. SMTP acceptance is not proof of final delivery; an unusual database commit failure after SMTP accepts a message could leave an unusable link. The resend endpoint is the recovery path. A durable delivery queue would need carefully protected token delivery material and is deferred.

The `local` profile defaults to Mailpit and an HTTP localhost link. Without that profile, startup requires explicit `PROJECT_MEMORY_SMTP_HOST`, `PROJECT_MEMORY_SMTP_USERNAME`, `PROJECT_MEMORY_SMTP_PASSWORD`, `PROJECT_MEMORY_MAIL_FROM`, and an HTTPS `PROJECT_MEMORY_VERIFICATION_URL`. SMTP authentication and STARTTLS are required outside the local profile. Never run the `local` profile in production. The production email provider remains undecided.

Spring Security permits only the listed identity routes and health; all other routes are denied. CSRF stays enabled, with exact-path exceptions for the three public setup POSTs because they cannot act through an authenticated session. Login and logout require a session-bound CSRF token. The local limiters reset on restart, are not shared across instances, and do not cover malformed bodies rejected before controllers. Timing differences or provider-specific recipient errors may still reveal whether resend sent an email; production requires shared rate limits, audit events, body-size limits, and a delivery review.

## Try login and logout from a browser

First register and verify a **fictional** account above. The Next.js `/login` screen is the recommended path. This console example shows the HTTP requests directly from `http://localhost:3000`. Use `localhost` for both origins, because `127.0.0.1` is a different cookie host. Do not paste a real password or token into a console or screenshot.

```js
const api = 'http://localhost:8080';
const first = await fetch(`${api}/api/auth/csrf`, { credentials: 'include' });
const { token } = await first.json();
const login = await fetch(`${api}/api/auth/login`, {
  method: 'POST', credentials: 'include',
  headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': token },
  body: JSON.stringify({ email: 'learner-demo-1@example.test', password: 'dummy-password-for-local-testing-123' }),
});
console.log(login.status); // 200 after verification; 401 for incorrect or unverified credentials
const me = await fetch(`${api}/api/auth/me`, { credentials: 'include' });
console.log(me.status, await me.json());
const next = await fetch(`${api}/api/auth/csrf`, { credentials: 'include' });
const { token: logoutToken } = await next.json();
const logout = await fetch(`${api}/api/auth/logout`, {
  method: 'POST', credentials: 'include', headers: { 'X-CSRF-TOKEN': logoutToken },
});
console.log(logout.status); // 204
```

`GET /api/auth/csrf` intentionally creates an anonymous server session to hold the synchronizer token. A login without that token returns `403` without creating a session. Successful login checks the stored BCrypt hash and verified flag, rotates the session ID, saves the authenticated `SecurityContext`, and returns only ID, email, and verified status. `GET /api/auth/me` requires that session; absent or expired sessions return `401`. Login errors for unknown, wrong-password, and unverified accounts all return the same `401`. Logout requires a fresh token, invalidates the session, and expires its cookie. Fetch a new CSRF token after login or logout because the old one is invalid. Browser code must keep the CSRF token in memory and never read the HttpOnly session cookie.

The default cookie is host-only `__Host-PMSESSION` with `Secure`, `HttpOnly`, `SameSite=Lax`, and `Path=/`; it requires production HTTPS. The `local` profile uses `PMSESSION_LOCAL` and `Secure=false` for loopback HTTP. Session idle timeout is 30 minutes. Sessions live in one application process; an absolute 12-hour limit, distributed session storage, distributed rate limits, audit events, and deployed HTTPS/cookie checks remain future work. The login limiter permits at most ten attempts per remote address and five per normalized email in ten minutes; it is an initial single-instance safeguard, not production abuse protection.

## Build and tests

### Local semantic search and safe existing-volume transition

The real project route `/projects/{projectId}/search` calls `POST /api/projects/{projectId}/search` with an authenticated session and CSRF token. The request is JSON such as `{"query":"fictional release plan","limit":5}`. It returns project-scoped passages, filename, page, chunk ID, and a citation reference. It does **not** call the generative Qwen3 model or invent an answer. OWNER, MEMBER, and VIEWER may search. OWNER/MEMBER may retry a FAILED embedding job at `POST /api/projects/{projectId}/documents/{documentId}/embeddings/retry` after its cooldown; both POSTs require CSRF.

The recommended embedding model is `qwen3-embedding:0.6b` with a fixed 1,024-dimensional profile. Check `ollama list` first. If it is absent, **you decide when** to run `ollama pull qwen3-embedding:0.6b` (approximately 639 MB). The backend never downloads a model. Keep Ollama bound to loopback for local use. Defaults are `PROJECT_MEMORY_OLLAMA_URL=http://127.0.0.1:11434`, `PROJECT_MEMORY_EMBEDDING_REQUEST_TIMEOUT_SECONDS=30`, and `PROJECT_MEMORY_EMBEDDING_DEADLINE_SECONDS=600`. A different model tag or digest cannot silently reuse the existing vectors; use a new versioned profile and backfill.

**For an existing PostgreSQL volume:** preserve `infra/.env` passwords and the named volume. The Compose image changes from `postgres:17` to `pgvector/pgvector:0.8.7-pg17-trixie`, retaining `/var/lib/postgresql/data`. Before recreating the container, check the actual PG major version, create a `pg_dump -Fc` backup outside Git, verify it with `pg_restore -l`, and rehearse its restore plus V8–V11 on a disposable PG17 pgvector container. Do not run `docker compose down -v`. Flyway will apply only migrations missing from the existing database when the backend next starts. V10 installs `vector` in `project_memory`, and V11 grants lease-checked functions to the restricted worker. The current local `infra/.env` may need a distinct `PROJECT_MEMORY_DB_WORKER_PASSWORD` added; keep the original migration and runtime passwords unchanged. The setup of the original volume is separate from CI's disposable Testcontainers databases.

The embedding worker reads at most eight chunks per call, renews a 90-second lease every 20 seconds, and uses at most three automatic attempts with backoff. The configured overall deadline is cooperative, not a hard process kill. Ollama failures leave text extraction READY while the embedding job retries or becomes FAILED. Real search requires READY embeddings.

### Ask Project with local generation (Part 9 source)

First confirm `ollama list` shows **both** `qwen3-embedding:0.6b` and `qwen3:4b-instruct`. The backend never pulls a model. If the generation model is absent, you may choose to run `ollama pull qwen3:4b-instruct` yourself; the download is about 2.5 GB. Keep Ollama on loopback. After signing in, open `/projects/{projectId}/ask` in the frontend. The API is `POST /api/projects/{projectId}/ask` with JSON `{"question":"When is the fictional release?"}`, the authenticated session cookie, and a fresh `X-CSRF-TOKEN` header from `GET /api/auth/csrf`. A VIEWER may ask. A non-member gets the same 404 as an unknown project; the eleventh question per user in ten minutes gets 429 with `Retry-After: 600`. Do not use a real confidential question in a screenshot or bug report.

The backend first retrieves project-filtered, RLS-protected chunks, then sends a bounded evidence prompt to the local generator without an open database transaction. It validates structured answer segments and exact cited quotes, and rechecks source visibility after generation. The response is either `ANSWERED` with server-generated document/page/chunk citations, or `INSUFFICIENT_EVIDENCE` with no segments. Model errors are sanitized 502/503/504 responses. The default generator settings are `PROJECT_MEMORY_GENERATION_MODEL=qwen3:4b-instruct`, `PROJECT_MEMORY_OLLAMA_URL=http://127.0.0.1:11434`, `PROJECT_MEMORY_GENERATION_TIMEOUT_SECONDS=90`, `PROJECT_MEMORY_GENERATION_MAX_OUTPUT_TOKENS=384`, `PROJECT_MEMORY_GENERATION_MAX_CONCURRENT=1`, and `PROJECT_MEMORY_ASK_MIN_SIMILARITY=0.45`. The endpoint configuration accepts only loopback hosts. The cutoff was chosen from a small fictional local embedding probe, not a production quality guarantee. No new database migration, chat history, streaming, or model tools are introduced. See the [evaluation baseline](../docs/evaluations/README.md).

From `backend/`:

```powershell
.\mvnw.cmd test
.\mvnw.cmd verify
```

`test` runs JUnit health, CORS, registration, verification, session, project/document service, storage, purge, API, configuration, and limiter tests without a database. `verify` also runs Flyway, identity, project/document API, RLS, and concurrency integration tests against disposable PostgreSQL containers via Testcontainers. Tests mock mail delivery, so CI needs Docker but not Mailpit. Test containers do not use or erase the named local Compose volume. CI uses JDK 21 and runs `verify`.

Flyway V1 creates the `project_memory` schema; V2 adds users; V3 adds hashed verification tokens; V4 adds project tables and RLS; V5 adds shared abuse limits; V6 adds document metadata, RLS, and narrow purge functions; V7 rotates purge attempts; V8 adds processing jobs and chunks; V9 adds narrow PDF worker functions; V10 adds pgvector, embedding profiles, jobs, vectors, RLS, triggers, and a READY-document backfill; V11 adds narrow embedding worker functions. V12 adds decision scan jobs, suggestions, confirmed decisions, evidence, RLS, and source invalidation; V13 adds narrow worker functions. Flyway's `flyway_schema_history` table records migrations. The local database uses separate migration, unprivileged runtime, and restricted worker logins. V12/V13 have been validated on disposable Testcontainers PostgreSQL only; the persistent local database has not been migrated in this Part 10 task. Do not edit an applied migration; create a new migration for later schema changes.

## Stop and persistence check

From the repository root:

```powershell
docker compose --env-file infra/.env -f infra/compose.yaml exec -T postgres psql -U project_memory -d project_memory -Atc "select installed_on from flyway_schema_history where version = '1'"
docker compose --env-file infra/.env -f infra/compose.yaml down
docker compose --env-file infra/.env -f infra/compose.yaml up -d --wait
docker compose --env-file infra/.env -f infra/compose.yaml exec -T postgres psql -U project_memory -d project_memory -Atc "select installed_on from flyway_schema_history where version = '1'"
```

The same timestamp before and after container recreation shows the named volume retained the database. `down` keeps the volume; `down -v` deletes it and should be used only when you intentionally want to erase local data.

## Decision Intelligence (Part 10 source)

After V12/V13 are reviewed and applied, sign in as an OWNER or MEMBER, upload a fictional text-based PDF, and wait for text processing to report `READY`. In the real project workspace, open `/projects/{projectId}/decisions`, select the PDF, and request a scan. The scan is asynchronous: a restricted database worker reads bounded chunks, asks local `qwen3:4b-instruct` for structured candidates, validates exact source labels and quotes, and stores only `PENDING` suggestions. The worker and model cannot approve anything. OWNER/MEMBER can review and edit wording, approve, reject, create manual decisions, or supersede an ACTIVE decision. VIEWER can read the resulting register and evidence but cannot write. Approval and supersession require a sign-in from the last ten minutes.

The endpoint family is `/api/projects/{projectId}/decision-scans`, `/decision-suggestions`, and `/decisions`; scan creation is `POST /api/projects/{projectId}/documents/{documentId}/decision-scan`. Browser writes use the existing session cookie and CSRF token. Use fictional data only when testing. `PROJECT_MEMORY_DECISION_MAX_CHUNKS` defaults to 64 and `PROJECT_MEMORY_DECISION_DEADLINE_SECONDS` to 900. A scan beyond the chunk limit fails `LIMIT_EXCEEDED`; the deadline is cooperative between bounded model calls, not a hard process kill. Worker leases last 90 seconds and renew every 20 seconds. Automatic retries stop after three attempts with 30-second and two-minute backoffs; OWNER/MEMBER can request at most two manual retries after a five-minute cooldown. A source deletion or reprocessing makes pending suggestions stale and removes saved excerpts.

See the [decision evaluation notes](../docs/evaluations/DECISIONS.md) for historical evaluation context. Evaluation scripts and fixtures are not included in this portfolio snapshot.

The opt-in `DecisionLocalSmokeIT` ran with generated fictional PDFs, disposable Testcontainers PostgreSQL, and the already-installed local `qwen3:4b-instruct`. To repeat it on Windows, start Docker Desktop and Ollama, set `PROJECT_MEMORY_RUN_DECISION_SMOKE=true` for the command session, then run `.\mvnw.cmd --batch-mode '-Dtest=DecisionCandidateValidatorTest' '-Dit.test=DecisionLocalSmokeIT' verify` from `backend/`. The test uploads PDFs into a unique temporary `backend/target` directory and removes that directory after completion. Ordinary `verify` skips it because CI does not require a model. It uses MockMvc test identities and is not an interactive browser or actual login-cookie test.

## Troubleshooting

- **Docker connection error:** start Docker Desktop and wait for its Linux engine to be ready. Run `docker info` to check.
- **Port 5433 in use:** stop the conflicting local process or change the Compose host port and `PROJECT_MEMORY_DB_URL` together.
- **Port 8025 or 1025 in use:** stop the conflicting process or change the corresponding Mailpit host port; if SMTP moves, also set `PROJECT_MEMORY_SMTP_PORT` for the API.
- **Database password rejected:** the named volume keeps the migration password from its first initialization. Use the original password; editing `infra/.env` alone does not change an existing database role. The runtime role is created on first V4 startup and its password is not silently changed later.
- **Maven cannot download dependencies:** check internet access and rerun the wrapper. It downloads to your user Maven cache, not the repository.
- **API fails during startup:** confirm PostgreSQL is healthy with `docker compose --env-file infra/.env -f infra/compose.yaml ps` and that the backend uses the same password.

These local defaults are not a production deployment design. Project authorization, RLS, project-action audit records, database-backed project change limits, and private local document storage exist. Deployed HTTPS verification, distributed identity limits and sessions, identity audit events, audit retention, expired-token cleanup, invitation delivery, parser isolation, and production storage operations remain planned in `docs/SECURITY.md`.
