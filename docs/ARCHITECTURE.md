# Project Memory — Planned Architecture

This is a V1 plan and set of boundaries, not a claim that every component exists. Identity, real project/membership APIs, private PDF storage, asynchronous PDF text extraction, Part 8 local embeddings and project-scoped evidence search, Part 9 evidence-cited Ask answers, and Part 10 decision scanning/review exist in source. The existing local PostgreSQL volume was backed up, rehearsed on a disposable database, and migrated to V11 on the PG17 pgvector image. Part 10 V12/V13 have been tested in disposable PostgreSQL only; they have not been applied to the persistent volume. Overview and the separate `/documents` route are still mock previews.

The detailed V1 threat model, permission matrix, session and CSRF design, upload rules, RLS approach, and implementation gates are in [SECURITY.md](SECURITY.md). Most product security controls remain planned. Current safeguards include loopback-bound services, a required database password, exact-origin local CORS rules, password hashing, narrow public account-setup routes, verified-user sessions, CSRF protection, and initial local rate limits.

## System view

```mermaid
flowchart LR
    U[Browser] --> F[Next.js frontend]
    F -->|authenticated API requests| B[Spring Boot backend]
    B --> P[(PostgreSQL + pgvector)]
    B --> S[(Protected document storage)]
    B --> O[Ollama: generation + embeddings]
```

The frontend and backend are separate applications in one monorepo. The frontend owns routing, presentation, forms, accessibility, and request state. Overview and `/documents` use fictional fixtures; `/projects`, nested document routes, Search evidence, Ask Project, and Decisions call authenticated APIs. Identity routes restore account state through `/api/auth/me`. Client guards and hidden controls improve presentation only; Spring Security, project services, `DocumentService`, search/Ask/decision services, and PostgreSQL RLS enforce access. The backend owns health, identity, project, membership, PDF document, evidence-search, Ask, and decision endpoints, JDBC repositories, and Flyway migrations. Registration creates an unverified user and hashed token in one database transaction; verification consumes the token under a row lock. Login checks BCrypt and stores authentication in a server-side HTTP session. Project creation writes a project and initial OWNER membership atomically; membership changes check current roles and recent login. `DocumentStorage` separates private filesystem bytes from metadata in PostgreSQL; `DocumentPurgeService` retries deletion-pending files. `DocumentProcessingWorker` prepares text chunks. `EmbeddingWorker` independently turns READY chunks into local-model vectors through restricted database functions. `SearchAccess` checks membership and rate before Ollama; `SearchRepository` checks membership again in new RLS-scoped transactions. `DecisionDetectionWorker` reads ready chunks through narrow worker functions, uses a shared bounded Ollama client, and publishes only lease-valid results. `DecisionService` owns the human review transaction and evidence checks. Production storage/backup implementation remains undecided.

The existing Compose bootstrap login remains the Flyway migration login. A separate `project_memory_runtime` login is created at startup with a different ignored local password; its pooled connections do not own tables, hold superuser privileges, or have `BYPASSRLS`. Flyway V1 creates the schema, V2 users, V3 hashed verification tokens, V4 project/membership/audit tables and RLS, and V5 database-backed project change limits. V10 installs pgvector and embedding tables; V11 adds narrow embedding-worker capabilities. `ProjectScope` uses transaction-local actor/project settings; missing context exposes no project rows. The Spring process still receives the migration credential at startup; production should separate that job. Mailpit is a loopback-only fake inbox and does not deliver real email.

Part 7 adds a second restricted login, `project_memory_worker`, with its own ignored password. It has no table grants and uses only narrow functions to claim jobs, renew leases, finish chunks, and record safe failure codes. User requests still use `project_memory_runtime` and transaction-local actor/project context. The worker identity is confined to scheduled backend work; it cannot be used as an authenticated user or to bypass document APIs.

## Backend module boundaries

The Java application is a modular monolith. Its `health`, `auth`, `config`, and `projects` packages are present. The later module names below describe planned ownership; they do not require separate services.

| Module | Owns |
| --- | --- |
| Identity | Email/password registration and verification, password reset, Spring Security sessions, and CSRF |
| Projects | Project creation, membership, roles, permission policy |
| Documents | PDF upload metadata, protected original access, deletion retry, text extraction, page-local chunks, processing status and retry |
| Search | Local embeddings, pgvector jobs, project-scoped evidence retrieval, and bounded Ask Project answer generation with validated source references |
| Decisions | Suggested decisions, human review, manual decisions, active/superseded history, evidence links |
| Activity | Project event recording and feed |

The modules may share a database, but cross-module operations should go through explicit application services. Controllers remain thin. Authorization belongs in backend services at the point of each project-scoped operation, including document download, retrieval, and AI calls. A frontend role check is only a usability aid.

## Core records and relationships

- User and Project; Membership links a user to a project with one role. User records include email verification state; verification and reset tokens are hashed, expiring, and single use.
- `Document` belongs to one project and stores metadata, a private storage reference, ingestion state, and archive/deletion state.
- `DocumentChunk` belongs to a document and stores text, stable order, page number, and offsets in normalized page text. `EmbeddingProfile` versions model identity and dimensions; `DocumentEmbeddingJob` tracks work separately from text extraction; `ChunkEmbedding` belongs to a source chunk, document, project, and profile. Runtime search filters by project and RLS.
- `DecisionSuggestion` belongs to a project, has `PENDING`, `APPROVED`, `REJECTED`, or `STALE` status, and references source evidence. Approval creates a separate confirmed decision; a pending suggestion is not itself a verified decision. Source removal scrubs suggestion wording and excerpts.
- `Decision` belongs to a project and has `ACTIVE` or `SUPERSEDED` status. Evidence links and supersession relationships preserve the record of why it was accepted and what replaced it; deleted sources are represented by tombstones.
- `ActivityEvent` belongs to a project and records meaningful human and processing events.

Flyway V1 creates the `project_memory` schema. V2 adds UUID-based users with normalized-email uniqueness, password hashes, an unverified default, and timestamps. V3 stores user-linked SHA-256 verification-token hashes, expiry, consumption, and revocation. V4 adds UUID projects, unique memberships, project audit events, RLS policies, and least-privilege grants. V5 adds shared project change limits. V6 adds PDF metadata, document RLS, and narrow deletion-purge functions. V7 records purge attempts. V8 adds processing jobs and page-local chunks with RLS; V9 adds narrowly granted worker, retry, and cancellation functions. V10 adds pgvector, profiles, embedding jobs/vectors, RLS, triggers, and backfill; V11 adds narrow embedding-worker functions. V12 adds decision jobs, suggestions, decisions, evidence, RLS, and source-invalidation triggers; V13 adds narrow decision-worker capabilities. V12/V13 are still draft for the persistent database and were validated only in disposable Testcontainers.

## Document and AI flows

### Ingestion

1. Implemented for PDF: check the actor's project membership and upload permission.
2. Implemented for PDF: validate file type and size, store the original privately, and create document metadata.
3. Implemented for text-based PDFs: claim a committed job with a lease, extract page text through PDFBox, and save deterministic page-local chunks in PostgreSQL.
4. Implemented: show PENDING, PROCESSING, READY, NO_TEXT, or FAILED in the real project UI. Eligible OWNER/MEMBER users may retry FAILED processing.
5. Implemented in Part 8: queue independent embedding work after READY text, generate vectors with local Ollama, and publish only a complete leased profile. The real project search UI retrieves source snippets once a document's embedding job completes.
6. Implemented in Part 10 source: an OWNER/MEMBER explicitly requests a bounded scan of a READY document; a leased worker extracts possible decisions and creates `PENDING` suggestions. Detection does not publish a confirmed decision.

Processing runs in the existing Spring Boot process but uses PostgreSQL jobs instead of an in-memory queue. The separate `project_memory_worker` login has no direct document/chunk table privileges and invokes narrow `SECURITY DEFINER` functions. A 90-second lease is renewed every 20 seconds until a configurable cooperative deadline. Expired leases can be reclaimed; a stale token cannot publish chunks. Three automatic attempts use 30-second then two-minute delays. An OWNER or MEMBER may request up to two manual retries after a five-minute cooldown. In-process PDF parsing has no hard per-page timeout or parser sandbox; that remains production hardening.

### Ask Project (implemented in Part 9 source)

1. `AskController` receives an authenticated, CSRF-protected `POST /api/projects/{projectId}/ask` with a 3–500 character question. `ProjectAuthorization.requireAsk` checks membership and enforces a separate database-backed limit of ten Ask requests per user per ten minutes before any Ollama call.
2. `SearchService.retrieveForAsk` uses the existing versioned embedding provider and exact pgvector cosine search. `SearchRepository.search` rechecks membership and uses project-filtered SQL plus PostgreSQL RLS in a short transaction. Existing Search evidence behavior remains separate.
3. `EvidenceContextBuilder` keeps at most five high-scoring passages, three per document, 1,200 codepoints per passage and 5,000 total. Its default 0.45 similarity threshold retained all gold sources in the small fictional local embedding probe, including a 0.459 paraphrase; real-project quality calibration remains open. It serializes retrieved text as untrusted JSON data alongside a system instruction.
4. `GenerationProvider` allows a replaceable implementation. `OllamaGenerationProvider` calls loopback `qwen3:4b-instruct` with a structured JSON response schema, one concurrent call by default, 384 output tokens, a 90-second request/body deadline, and a 32 KiB response cap. No DB transaction remains open during the external call. The model receives no tools, database or filesystem capability.
5. `CitationValidator` accepts only selected evidence labels, exact quotes from the selected passage, and bounded answer segments. A limited day/month/number anchor check rejects some plainly unsupported claims. It creates document/page/chunk references from server-side search hits, not model-supplied metadata. This does not prove semantic truth or complete faithfulness.
6. In a new transaction `SearchRepository.requireVisibleEvidence` rechecks membership, ACTIVE documents, READY jobs, chunk identity/content, and active profile under RLS. If a member or source changed during generation, the answer is discarded. Insufficient evidence produces an explicit abstention. The real project UI links citations to the authorized document detail and page hint; it does not persist conversation history or stream output.

The fictional evaluation baseline, repeatable runner, manual correctness/faithfulness rubric, and observed test limits are in [evaluations/README.md](evaluations/README.md). No new migration was needed; Ask uses existing audit/RLS structures.

### Decision review

An authorized reviewer examines a `PENDING` suggestion and its evidence, then confirms it, edits and confirms it, or rejects it. Approval and supersession require recent login. Manual creation follows the same permission rules; linked evidence is optional and absence is labeled. Superseding an ACTIVE decision creates a new record linked to the old one and retains the prior confirmed wording. A deleted or reprocessed source marks evidence unavailable and scrubs stored excerpts and suggestion text; approved decision wording remains as human-confirmed history and may itself contain copied source text. Review permissions follow the matrix in [SECURITY.md](SECURITY.md). The service locks rows and checks version/status; same-project foreign keys and unique replacement indexes prevent cross-project or multiple replacements.

Document archival remains planned. OWNER-requested deletion marks a PDF deletion-pending, cancels processing, and removes its chunks and vectors in the same database transaction, immediately blocks list/detail/download/search, and attempts private-file removal after commit. The existing purge retries up to 50 pending originals each minute. Worker completion locks the document and rejects stale leases or deleted documents. PostgreSQL and filesystem changes are not one atomic transaction: rollback cleanup covers ordinary upload failures, while abrupt process loss can leave a private orphan requiring operator reconciliation. Generated-answer citation identity and quote validation now exist; semantic faithfulness still needs human evaluation. Backup expiry depends on eventual hosting.

## Security and privacy boundaries

- Enforce the permission matrix in [SECURITY.md](SECURITY.md) in backend services for every project-scoped operation; deny access when the check fails.
- Scope SQL queries, vector retrieval, document download, and citation resolution to the authorized project. Add PostgreSQL row-level security to project-scoped tables where practical, using an unprivileged runtime role and transaction-local tenant context.
- Keep uploads and credentials private. Validate incoming files, limit sizes, and avoid exposing storage paths or secrets to the browser.
- Treat uploaded text and model output as untrusted. Source documents may contain instructions aimed at the model; they must not override system behavior or authorization.
- Store configuration through environment variables or local untracked files. Commit examples only, never secrets or real environment files.
- Use Flyway migrations for every schema change. Preserve decision and review history rather than silently rewriting it.

## Repository layout

The frontend, backend PDF document package, local PostgreSQL Compose file, and separate CI workflows are present. Future business packages and infrastructure will be added with their features.

    /
    +-- .gitignore
    +-- AGENTS.md
    +-- README.md
    +-- docs/
    |   +-- PROJECT_CONTEXT.md
    |   +-- ARCHITECTURE.md
    |   +-- SECURITY.md
    +-- frontend/             # Next.js real identity/projects/documents plus marked demo views
    |   +-- src/
    |       +-- app/          # routes and layouts
    |       +-- components/   # shared UI and feature components
    |       +-- features/     # project, documents, ask, decisions, etc.
    |       +-- lib/          # navigation and utilities
    +-- backend/              # Spring Boot identity, projects, documents, RLS, migrations, tests
    |   +-- src/main/java/com/projectmemory/
    |   +-- src/main/resources/db/migration/
    |   +-- src/test/java/com/projectmemory/
    +-- infra/compose.yaml    # loopback-only local PostgreSQL and Mailpit
    +-- .github/workflows/    # frontend and backend CI; no deployment

Keep root configuration small. Add directories when the corresponding increment starts, rather than creating empty architecture in advance.
