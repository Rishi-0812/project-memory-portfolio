# Project Memory

**An evidence-grounded workspace for project knowledge and technical decisions.**

Project Memory helps software teams find answers in their project documents and preserve the reasoning behind decisions. Teams can upload PDFs, search their contents, ask questions with source citations, and review AI-suggested decisions before adding them to a shared register.

The project demonstrates a full-stack approach to local AI, asynchronous document processing, and project-level data isolation. It is designed for local portfolio demonstrations and development. A public production deployment has not been verified.

## Explore the workspace

Sign in and open **My projects** to work with real project data. The separate public Overview and Documents routes use fictional previews and do not demonstrate authenticated API behavior.

## Screenshots

The live project workspace uses fictional Harbor Atlas data in an isolated local environment.

### Project workspace

![Project workspace](docs/screenshots/project-workspace.png)

### Documents and processing

![Project documents and processing status](docs/screenshots/project-documents.png)

### Ask Project

![Ask Project answer with a source citation](docs/screenshots/ask-project-citations.png)

### Decision review

![Pending decision suggestions with source evidence](docs/screenshots/decision-review.png)

### Decision history

![Confirmed decisions with linked evidence](docs/screenshots/decision-history.png)

## Key features

- **Accounts and projects** — Register, verify an email through the local inbox, sign in, and create projects. Owners manage membership with OWNER, MEMBER, and VIEWER roles.
- **Private documents** — Authorized members upload text-based PDFs. The backend validates uploads, stores originals privately, and exposes processing status and authorized downloads.
- **Evidence search** — Background jobs extract page-referenced text, split it into chunks, and generate embeddings. Search retrieves relevant passages from the selected project.
- **Ask Project** — Ask a natural-language question and inspect the answer alongside validated document citations. The service can return an insufficient-evidence response.
- **Decision Intelligence** — Request a scan of a ready document, review pending suggestions, and approve, edit, or reject them. A decision register supports manual decisions and supersession while preserving history.

## Technology stack

| Area | Technologies | Role |
| --- | --- | --- |
| Frontend | Next.js, React, TypeScript, Tailwind CSS, Radix UI | App Router pages, interactive forms, and accessible interface controls |
| Backend | Java 21, Spring Boot, Spring Security, JDBC | REST APIs, authorization, transactions, and scheduled processing |
| Data | PostgreSQL 17, pgvector, Flyway | Relational records, vector similarity search, and versioned migrations |
| Documents | Apache PDFBox | PDF validation and text extraction |
| AI | Ollama, Qwen3 embedding and generation models | Local embeddings, grounded answers, and candidate decision extraction |
| Local services | Docker Compose, Mailpit | PostgreSQL and a local verification-email inbox |
| Testing | JUnit, Spring test support, Testcontainers, Vitest, React Testing Library | Backend behavior, disposable PostgreSQL integration tests, and frontend interactions |
| CI | GitHub Actions | Automated backend and frontend checks |

## Architecture

```mermaid
flowchart TD
    U[Browser] --> F[Next.js frontend]
    F -->|Session cookie and CSRF-protected requests| B
    subgraph backend["Spring Boot process"]
      B[Spring Boot API]
      W[Scheduled background workers]
    end
    B --> P[(PostgreSQL and pgvector)]
    B --> S[(Private document storage)]
    B -->|Embeddings and generation| O[Local Ollama]
    W -->|Leased jobs and results| P
    W -->|Read PDFs| S
    W -->|Embeddings and decision candidates| O
```

The frontend handles navigation and presentation. The modular Spring Boot application owns identity, projects, documents, search, and decisions. API services use PostgreSQL for metadata, memberships, job state, chunks, vectors, and decision history. Original PDFs live in private server-side storage.

Scheduled workers run inside the backend process. They coordinate through database-backed leases and bounded retries, allowing processing to continue independently of an upload request. The backend calls the local Ollama endpoint for model inference.

## Workflows

### Ask Project

1. A signed-in user submits a question in a project.
2. The backend checks membership before retrieving evidence.
3. The embedding model and pgvector search identify relevant chunks within the project.
4. The local generation model receives bounded source passages and proposes an answer.
5. The backend validates citation references and quoted evidence, rechecks source visibility, and returns citations or an insufficient-evidence response.

A valid citation links to source evidence. It does not guarantee that every generated claim is correct.

### Decision Intelligence

1. An OWNER or MEMBER requests a scan of a ready PDF.
2. A background job reads bounded document evidence and asks the local model for candidate decisions.
3. The backend checks candidate content and supporting quotations.
4. Candidates are stored as PENDING suggestions.
5. An authorized human reviews, edits, approves, or rejects each suggestion.
6. Approved decisions enter the register. Supersession preserves the previous decision and its evidence history.

**AI suggestions never become confirmed decisions automatically.**

## Security and data boundaries

- Spring Security uses server-side sessions with HTTP-only cookies and CSRF protection for state-changing requests. The local profile permits HTTP cookies for local development. The default configuration requires secure cookies.
- Backend services check project membership and permissions. OWNER manages membership and can request document deletion. OWNER and MEMBER can upload and review decisions. VIEWER has read access.
- PostgreSQL row-level security adds project isolation. Runtime and worker roles have restricted privileges, and workers use narrow database functions.
- PDFs are stored outside the frontend public directory and downloaded through authorized API routes.
- Retrieved text and model output are treated as untrusted. Model responses are bounded and checked before citations or suggestions are stored.

This is a local development configuration. Production HTTPS and cookie behavior, parser isolation, storage quotas, distributed identity controls, retention, and backup operations still need deployment-specific work. Sensitive changes can require a recent login.

## Local setup

### Prerequisites

- JDK 21 and a working Java installation
- Node.js 24 and npm
- Docker with a running Linux-compatible engine and Docker Compose supporting `up --wait`
- Ollama for embeddings, Ask Project, and decision scans
- Internet access for dependency, container image, and model downloads

Commands below use Windows PowerShell and assume the repository root as the starting directory unless noted.

### 1. Configure local credentials

For a **fresh setup only**, copy the example file.

```powershell
Copy-Item infra/.env.example infra/.env
```

Edit the ignored `infra/.env` locally and set distinct, strong values for these names.

- `PROJECT_MEMORY_DB_PASSWORD`
- `PROJECT_MEMORY_DB_RUNTIME_PASSWORD`
- `PROJECT_MEMORY_DB_WORKER_PASSWORD`

Use URL-safe random values for the runtime and worker passwords. Keep the file private.

If a Docker volume already exists, preserve its credentials and inspect its migration state before starting the backend. Changing the file does not change existing database role passwords. Back up and review an existing database before applying newer migrations. A fresh volume is initialized by Compose and migrated by Flyway at backend startup.

### 2. Start PostgreSQL and Mailpit

```powershell
docker compose --env-file infra/.env -f infra/compose.yaml up -d --wait
```

### 3. Start the backend

In a new PowerShell terminal, from the repository root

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

.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

The Maven wrapper downloads Maven if needed. Flyway applies pending migrations using the migration login. The application uses a restricted runtime login for ordinary requests.

### 4. Start the frontend

In another PowerShell terminal, from the repository root

```powershell
cd frontend
npm ci
npm run dev
```

### 5. Enable local AI

Install and start Ollama locally, then download the configured models if they are not already installed.

```powershell
ollama pull qwen3-embedding:0.6b
ollama pull qwen3:4b-instruct
ollama list
```

The backend expects Ollama on the loopback address at port 11434. The models require additional disk space and memory. The backend does not download them automatically.

### 6. Open the application

| Service | Local address |
| --- | --- |
| Frontend | [http://localhost:3000](http://localhost:3000) |
| Backend health | [http://127.0.0.1:8080/api/health](http://127.0.0.1:8080/api/health) |
| Mailpit inbox | [http://127.0.0.1:8025](http://127.0.0.1:8025) |
| PostgreSQL | Loopback port 5433 |
| Ollama | Loopback port 11434 |

Register with a fictional address, open its verification message in Mailpit, and sign in. Use `localhost` consistently for browser authentication. Create a project, upload a fictional text-based PDF, and wait for processing and embedding jobs before searching or asking questions.

The setup commands follow the repository configuration. A clean-clone end-to-end installation has not yet been verified during this documentation update.

## Testing and CI

From `frontend/`, install dependencies with `npm ci` on a fresh checkout, then run

```powershell
npm run lint
npm test
npm run build
```

Vitest and React Testing Library cover component behavior and API interactions. From `backend/`, the Maven wrapper runs unit tests with `test` and includes Failsafe integration tests at the `verify` phase.

```powershell
.\mvnw.cmd test
.\mvnw.cmd verify
```

Use Java 21. Integration tests require a running Docker engine and access to the PostgreSQL image used by Testcontainers. The opt-in `DecisionLocalSmokeIT` also requires a local Ollama model; ordinary CI leaves its opt-in variable unset. The standard CI workflow does not start the Compose database or Mailpit.

GitHub Actions has separate [frontend](.github/workflows/frontend-ci.yml) and [backend](.github/workflows/backend-ci.yml) workflows for pushes and pull requests targeting `main`. Frontend CI installs from the lockfile, runs lint, tests and the production build, and performs dependency reporting. Backend CI uses Java 21, checks Docker availability and runs Maven `verify` on Ubuntu. Workflow results are available in the repository’s Actions tab once published.

Local verification of this portfolio copy passed frontend lint, the production build and 32 selected feature tests across seven files. Java 21 compiled and packaged the backend, and eight selected unit tests passed. The complete backend suite and integration tests were not run in this local verification. A previous frontend run passed all 46 tests across nine files. GitHub Actions results have not been confirmed.

The [AI evaluation notes](docs/evaluations/README.md) describe the fictional evaluation approach. Citation checks establish links to source passages, not a guarantee that an interpretation is correct.
## Limitations and future work

- PDF ingestion supports text-based PDFs. OCR, encrypted PDFs, Markdown, and TXT ingestion are outside the current implementation.
- The public Overview and Documents pages are mock previews. Use the signed-in project workspace for live workflows. Activity and some settings screens remain placeholders.
- Model quality depends on source material and local model behavior. Citation validation cannot prove semantic correctness.
- Password reset, production email delivery, invitations, archival, and production operations remain future work.
- Production deployment and security hardening require further verification.

## Technical documentation

- [Project context and scope](docs/PROJECT_CONTEXT.md)
- [Architecture and implementation boundaries](docs/ARCHITECTURE.md)
- [Security model and limitations](docs/SECURITY.md)
- [Backend setup and API details](backend/README.md)
- [AI evaluation methodology](docs/evaluations/README.md)

The repository is a locally runnable portfolio project. Public production hosting has not been established.
