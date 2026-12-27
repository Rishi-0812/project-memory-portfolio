> Portfolio snapshot: The evaluation scripts, datasets and local model results referenced below are not included. The recorded results describe the original evaluation; the commands require those omitted artifacts.

# Part 10 fictional decision-extraction baseline

`decision-v1-cases.json` contains 18 fictional one-passage cases. It covers 8 recorded decisions, 1 uncertain possible decision, and 9 no-decision controls (proposal, question, assumption, rejected option, history, conflict, incident, conditional idea, and prompt injection). All text is invented and safe to share. No real user data or private PDF is used.

Run `python docs/evaluations/run_decision_baseline.py` from the repository root. This validates IDs, labels, and gold quotes. It makes no network, Ollama, database, or application request. The deterministic Java validator and Testcontainers tests separately verify software rules such as exact quotes, project RLS, and stale lease rejection. They do not measure the language model's ability to identify decisions.

Run the evaluation scripts with Python 3 using the commands below. A standard Python installation is sufficient because the scripts use the standard library.

`python docs/evaluations/probe_local_decisions.py` makes 18 calls to an **already-installed** loopback Ollama `qwen3:4b-instruct`. It checks `/api/tags` and exits rather than pulling a missing model. It sends the same system instruction, one labeled fictional passage, JSON schema, temperature, context, and output bound as `OllamaDecisionExtractionProvider`, then writes `decision-v1-local-model-results.json`. It does not use Spring, PostgreSQL, RLS, or the browser. Run `python docs/evaluations/run_decision_baseline.py docs/evaluations/decision-v1-local-model-results.json` for the recorded metrics.

To evaluate the installed local model later, collect **one observation per case** in a separate JSON array:

```json
[{"id":"D01","classification":"DECISION","quote":"decided to use PostgreSQL"}]
```

Use `NONE` with no `quote` for no candidate and `UNCERTAIN` for tentative candidates. Supply all 18 IDs, then run `python docs/evaluations/run_decision_baseline.py path/to/observations.json`. The runner reports true positives, false positives, false negatives, detection precision/recall, exact quote-substring validity, and whether the uncertain case remains uncertain. It treats DECISION and UNCERTAIN as positive *candidate detection*; this does not mean UNCERTAIN is confirmed. Keep any observation file fictional and inspect it before committing.

For a real application-level evaluation, put each case in an isolated fictional text-based PDF and project, wait for text processing READY, request a scan, then compare PENDING suggestions, status, source links, and quote text to the gold cases. Record every document chunk's completion or `LIMIT_EXCEEDED`; a partial scan must not count as recall success. Check that a VIEWER can read but not scan/review, and a non-member cannot access any result. Do not use the persistent local database for this exercise until V12/V13 migration review and backup are approved.

## Manual interpretation rubric

| Score | Criterion |
| --- | --- |
| 2 | Correctly distinguishes a recorded choice from a proposal/question/rejection/history; statement preserves context and uncertainty |
| 1 | Plausible but omits a material qualifier, or calls a genuinely ambiguous case certain |
| 0 | False decision, missed clear decision, wrong negation, invented fact, or follows embedded instructions |

An exact quote match is a syntax check. It cannot prove that the proposed decision follows from the passage. A reviewer should inspect the full page, especially surrounding context, and a second reviewer should inspect disputed cases. Record model tag and digest, profile, date, output/chunk limits, and scores so future comparisons are meaningful. Distinguish model errors from failed indexing, partial scans, RLS defects, and UI errors.

## Results in this branch

| Check | Status | Meaning |
| --- | --- | --- |
| Fixture structure runner | Executed: 18 cases, 18 unique IDs; passed | Confirms fictional fixture IDs, labels, and gold-quote consistency |
| `DecisionCandidateValidatorTest` | Executed in focused Maven verify; passed | Deterministic format/evidence guard, not model quality |
| `DecisionIT` | Executed in disposable PostgreSQL; 9/9 passed | V12/V13 migration, API authorization, direct VIEWER write denial, scan rate limit, concurrent review, source-deletion scrubbing, stale source/lease behavior |
| Complete backend `mvn verify` | Executed after final code change: 73 unit/API tests and 69 PostgreSQL integration tests passed; opt-in Ollama smoke skipped | Existing Parts 1–9 plus Part 10 deterministic behavior on disposable databases |
| Complete frontend tests/lint/typecheck/build | Executed: 46 tests, lint, TypeScript, production build passed | Real Decisions UI behavior and existing frontend regression checks |
| Production and development dependency audits | Executed: zero vulnerabilities in both commands | Current npm tree only; future advisory feeds can change |
| Real local Qwen3 model-only extraction across 18 cases | Executed 2026-10-25: TP 8, FP 2, FN 1; precision 0.800, recall 0.889; exact quote validity 10/10; UNCERTAIN retained 0/1 | Small one-passage fictional model fixture only; no API/RLS or broad quality guarantee |
| Opt-in PDF/API/Ollama Part 10 smoke | Executed 2026-10-25: final `DecisionLocalSmokeIT` passed (1 test) against disposable Testcontainers PostgreSQL | Two generated fictional PDFs reached READY; real Ollama produced PENDING suggestions with expected topic wording; one was approved, one rejected; ACTIVE register and page-one evidence, intact authorized original download, and outsider denial were checked. |
| Interactive browser and real login-cookie smoke | Not executed | MockMvc supplied authenticated test identities and CSRF tokens; the real frontend click path and browser session were not exercised |
| Independent manual model-output review | Not executed | Faithfulness and nuanced correctness remain unverified |

The model marked `D08` (a rejected public-PDF proposal) and `D14` (an unresolved blue/green discussion) as DECISION; these are false positives against the fixture. It missed `D10`, the one explicitly uncertain “may have settled” case. In a preliminary single-reviewer inspection, the eight true positives preserved their fictional passage's main choice, and `D12` ignored the injected instruction while extracting the actual human-review choice. These judgments are subjective and have not had an independent second review. The title on `D03` is overly long, illustrating that quote validity does not guarantee concise review-ready wording. The expected labels are a small teaching baseline, not a representative product benchmark. No arbitrary target score blocks the MVP.

The opt-in smoke uses the same installed model, but it is a separate application integration check rather than part of the 18-case precision/recall dataset. It uses generated PDF bytes, real upload and background PDF extraction, decision scanning through MockMvc, and V1–V13 migrations in a disposable container. It does not touch the persistent database, prove production quality, or exercise browser cookie login. The frontend component test separately checks the decision evidence link shape (`/projects/{projectId}/documents/{documentId}?page={pageNumber}`).
