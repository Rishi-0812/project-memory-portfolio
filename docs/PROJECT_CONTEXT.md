# Project Memory — Project Context

## Purpose

Project Memory is an AI-powered project knowledge and decision workspace for software teams. It helps a team organize project documents, ask questions about its own material, and preserve what decisions were made, why they were made, and the evidence behind them.

The product's defining principle is **evidence-grounded project knowledge with human-verified decisions**. An AI response or detected decision is a draft interpretation of source material; it is never a substitute for the source or for a human reviewer's judgment.

## V1 scope

1. Users can register with email and password, verify their email, securely reset a forgotten password, authenticate, and create projects.
2. Projects have memberships with `OWNER`, `MEMBER`, and `VIEWER` roles.
3. Members with appropriate permission can upload PDF, Markdown, and TXT documents.
4. The system extracts text, splits it into chunks, generates embeddings, and stores searchable vectors.
5. **Ask Project** accepts a user's own natural-language question, retrieves relevant project evidence, and generates an answer with citations to that evidence. When evidence is insufficient, it says so.
6. The system detects potential decisions in documents and presents them as `PENDING` suggestions.
7. Authorized people can confirm, edit, or reject suggestions. They can also create decisions manually.
8. Confirmed decisions have an ACTIVE or SUPERSEDED history. Link supporting evidence when available; a manual decision without linked evidence is clearly labeled.
9. The UI includes Overview, Documents, Document Detail, Ask Project, Decisions, Decision Review, Activity, Members, and Settings screens.

## Product rules

- A suggestion is not a confirmed decision. UI copy and data models must distinguish them.
- AI answers must cite actual retrieved material from the current project. Citations should lead back to the source document and, where available, its page or section.
- A lack of adequate evidence must be visible to the user; the system must not invent an answer or a citation.
- Human reviewers have final authority over decision text, status, and supporting evidence. Manual decisions may omit linked evidence only when clearly labeled as having none.
- Superseding a decision preserves the old decision and its evidence links rather than overwriting history. A deleted source is shown as unavailable.
- Every project-scoped read or write is subject to backend membership and permission checks.

## V1 technology choices

| Area | Choice |
| --- | --- |
| Frontend | Next.js App Router, React, TypeScript, Tailwind CSS, shadcn/ui |
| Backend | Java 21, Spring Boot modular monolith |
| Database | PostgreSQL with pgvector |
| Local AI | Ollama with Qwen3 4B Instruct and Qwen3 Embedding 0.6B |
| Local infrastructure | Docker Compose |
| Version control | Git and GitHub |

Keep dependencies and operating costs modest. Do not add LangChain or LangGraph initially without a demonstrated need.

## Design reference

Figma file: https://www.figma.com/design/wv0eQ9Gtd2NNdzAtj192cD

| Screen | Figma node |
| --- | --- |
| Overview | `31:2` |
| Documents | `40:2` |
| Document Detail | `40:96` |
| Ask Project, answered state | `40:165` |
| Decision Review | `40:234` |

Visual direction: a professional light SaaS interface with a dark navy sidebar, restrained indigo accents, clear typography, accessible controls, and an evidence-first AI experience. These links and node IDs are references supplied by the project owner; this document does not claim the designs have been inspected. The owner approved using existing Project Workspace styling for the Part 10 Decisions screen; pixel-perfect Figma alignment is deferred to final UI polish.

## V1 security defaults

The explicit permission matrix and threat model are in [SECURITY.md](SECURITY.md). Spring Security uses server-side sessions with HTTP-only cookies and CSRF protection for login/logout and project/document writes; the local HTTP profile has an explicitly insecure-cookie override. The preferred production deployment serves UI and API through one HTTPS origin, which has not been deployed or verified. Real project, PDF document, evidence-search, Ask, and decision APIs enforce membership and role checks, and PostgreSQL RLS protects their records through an unprivileged runtime login. PDF uploads default to 20 MiB per file and use private server-side storage. Restricted background work produces page-referenced chunks, local-model embeddings, and decision candidates with bounded retries. OWNER deletion requests remove chunks/vectors and cancel jobs before retryable original-file purge; Part 10 also invalidates pending suggestions and scrubs source quotes. Part 9 adds local generated answers with bounded, server-validated citations and explicit abstention; answer correctness remains a model-quality limitation. Archival, configurable audit retention, and production backup expiry remain planned. Project, membership, document, search-request, Ask-request, and decision-review actions have initial audit coverage.

## Delivery approach

- Current implementation in source: a frontend shell, Overview, and the separate `/documents` list/detail using public fictional mock data. That demo's search, filtering, sample detail paging, and upload preview work only in the browser. Identity screens call real registration, verification, resend, login, current-user, and logout APIs. Verified users can use `/projects` for real project/membership work and `/projects/{projectId}/documents` for real PDF upload, list, metadata, download, OWNER deletion requests, and processing status. PDF text extraction and page-local chunks run asynchronously; Part 8 adds independent local embedding jobs, pgvector, and `/projects/{projectId}/search` evidence retrieval with project RLS. Part 9 adds `/projects/{projectId}/ask` with local generation, abstention, and server-validated source citations. Part 10 source adds `/projects/{projectId}/decisions`, explicit document scans, unverified suggestions, human review, manual decisions, supersession, and source-unavailable history. V12/V13 have been validated only in disposable Testcontainers PostgreSQL; the persistent local database remains at its previous version. Spring services and PostgreSQL RLS enforce project boundaries. Mailpit captures local verification messages. Markdown/TXT upload and Activity remain planned.
- Begin with the frontend foundation and application shell.
- Use mock data before backend integration.
- Build small, reviewable increments and explain meaningful architecture and technology choices.
- Favor readable, maintainable code over unnecessary abstraction.
- Run appropriate lint, build, and test checks for the work done.
- Explain each meaningful Git command and its purpose. Ask before destructive or history-rewriting Git operations. Do not push to GitHub without permission.

## Open details to settle during implementation

OCR and encrypted PDFs are excluded from V1. The following details remain open:

- The production email provider and delivery strategy, invitation flow, and final session lifetime settings. Local development uses Mailpit only.
- Edge cases for ownership transfer and future decision workflows beyond the implemented Part 10 review controls.
- The production storage and backup implementation, including its actual backup expiry schedule; the active-store deletion policy is in SECURITY.md.
- Operational scheduling and model-quality calibration for decision scans. PDF extraction, embeddings, and decision detection use separate database-backed leases in the modular monolith.
- Citation granularity for future Markdown/TXT files and future decision review refinements.
- The deployment-specific audit retention setting and access to detailed security records.
- Hosting and production deployment target.

Resolve these when an increment needs them; record accepted decisions in this repository.
