"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { ProjectGate, ProjectWorkspace } from "@/components/projects/project-workspace";
import { decisionsApi, decisionError, type DecisionEvidence, type DecisionScan, type DecisionSuggestion, type ProjectDecision } from "@/features/decisions/api";
import { documentsApi, type ProjectDocument } from "@/features/documents/api";
import { projectsApi, projectError, type Project } from "@/features/projects/api";

export function ProjectDecisions({ projectId }: { projectId: string }) {
  return <ProjectGate><Content key={projectId} projectId={projectId} /></ProjectGate>;
}

function Content({ projectId }: { projectId: string }) {
  const [projects, setProjects] = useState<Project[]>([]);
  const [project, setProject] = useState<Project | null>(null);
  const [documents, setDocuments] = useState<ProjectDocument[]>([]);
  const [scans, setScans] = useState<DecisionScan[]>([]);
  const [suggestions, setSuggestions] = useState<DecisionSuggestion[]>([]);
  const [decisions, setDecisions] = useState<ProjectDecision[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [source, setSource] = useState("");
  const [manualTitle, setManualTitle] = useState("");
  const [manualStatement, setManualStatement] = useState("");
  const [review, setReview] = useState<DecisionSuggestion | null>(null);
  const [reviewTitle, setReviewTitle] = useState("");
  const [reviewStatement, setReviewStatement] = useState("");
  const [reviewSupersedes, setReviewSupersedes] = useState("");
  const [replace, setReplace] = useState<ProjectDecision | null>(null);
  const [replaceTitle, setReplaceTitle] = useState("");
  const [replaceStatement, setReplaceStatement] = useState("");

  const load = useCallback(async () => {
    const [all, selected, docs, jobs, proposed, confirmed] = await Promise.all([
      projectsApi.list(), projectsApi.read(projectId), documentsApi.list(projectId),
      decisionsApi.scans(projectId), decisionsApi.suggestions(projectId), decisionsApi.decisions(projectId),
    ]);
    setProjects(all); setProject(selected); setDocuments(docs); setScans(jobs);
    setSuggestions(proposed); setDecisions(confirmed);
  }, [projectId]);

  useEffect(() => {
    let active = true;
    Promise.all([projectsApi.list(), projectsApi.read(projectId), documentsApi.list(projectId),
      decisionsApi.scans(projectId), decisionsApi.suggestions(projectId), decisionsApi.decisions(projectId)])
      .then(([all, selected, docs, jobs, proposed, confirmed]) => {
        if (!active) return;
        setProjects(all); setProject(selected); setDocuments(docs); setScans(jobs);
        setSuggestions(proposed); setDecisions(confirmed);
      })
      .catch((cause) => { if (active) setError(projectError(cause)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [projectId]);

  useEffect(() => {
    if (!scans.some((scan) => scan.status === "PENDING" || scan.status === "PROCESSING")) return;
    const timer = window.setInterval(() => {
      void Promise.all([decisionsApi.scans(projectId), decisionsApi.suggestions(projectId)])
        .then(([jobs, proposed]) => { setScans(jobs); setSuggestions(proposed); })
        .catch(() => setError("Could not refresh scan status. Use Refresh to try again."));
    }, 5000);
    return () => window.clearInterval(timer);
  }, [projectId, scans]);

  async function act(work: () => Promise<unknown>, success: string) {
    if (busy) return;
    setBusy(true); setError(""); setNotice("");
    try { await work(); await load(); setNotice(success); }
    catch (cause) { setError(decisionError(cause)); }
    finally { setBusy(false); }
  }

  function beginReview(item: DecisionSuggestion) {
    setReview(item); setReviewTitle(item.title); setReviewStatement(item.statement);
    setReviewSupersedes(""); setError("");
  }

  function approve(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!review) return;
    void act(async () => {
      await decisionsApi.approve(projectId, review.id, review.version, reviewTitle, reviewStatement,
        reviewSupersedes || null);
      setReview(null);
    }, "Suggestion approved as a confirmed decision.");
  }

  function createManual(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void act(async () => {
      await decisionsApi.manual(projectId, manualTitle, manualStatement);
      setManualTitle(""); setManualStatement("");
    }, "Manual decision created. It has no linked evidence.");
  }

  function supersede(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!replace) return;
    void act(async () => {
      await decisionsApi.supersede(projectId, replace.id, replaceTitle, replaceStatement);
      setReplace(null);
    }, "Replacement saved. The prior decision is now superseded.");
  }

  if (loading) return <main role="status" className="mx-auto max-w-6xl px-4 py-12">Loading decisions…</main>;
  if (!project) return <main className="mx-auto max-w-6xl px-4 py-12"><p role="alert">{error || "Project unavailable."}</p><Link href="/projects" className="text-primary underline">Back to projects</Link></main>;
  const canReview = project.role === "OWNER" || project.role === "MEMBER";
  const active = decisions.filter((item) => item.status === "ACTIVE");

  return <ProjectWorkspace projects={projects} selectedId={projectId}>
    <div className="space-y-8">
      <header>
        <p className="text-xs font-semibold uppercase tracking-widest text-primary">Human-verified project knowledge</p>
        <h1 className="mt-2 text-3xl font-semibold tracking-tight">Decisions for {project.name}</h1>
        <p className="mt-2 max-w-3xl text-sm text-muted-foreground">AI suggestions are unverified until an authorized person reviews them. Check the source before approving. Manual decisions can have no linked evidence and are labeled below.</p>
      </header>
      {error && <p role="alert" className="rounded-lg border border-destructive/30 bg-destructive/5 p-4 text-sm text-destructive">{error}</p>}
      {notice && <p role="status" className="rounded-lg bg-secondary p-4 text-sm">{notice}</p>}
      <div className="flex flex-wrap gap-3"><Button type="button" variant="outline" disabled={busy} onClick={() => void act(async () => {}, "Decisions refreshed.")}>Refresh</Button><Link href={`/projects/${projectId}/documents`} className="self-center text-sm font-semibold text-primary hover:underline">Browse documents</Link></div>

      {canReview && <section aria-labelledby="scan-heading" className="rounded-xl border border-border bg-white p-5 shadow-sm">
        <h2 id="scan-heading" className="text-xl font-semibold">Find possible decisions</h2>
        <p className="mt-1 text-sm text-muted-foreground">Scan an indexed PDF. Suggestions remain pending until reviewed; a scan may find none.</p>
        <div className="mt-4 flex flex-wrap items-end gap-3"><div className="min-w-56 flex-1"><label htmlFor="scan-source" className="block text-sm font-medium">Source PDF</label><select id="scan-source" value={source} onChange={(event) => setSource(event.target.value)} className="mt-2 w-full rounded-lg border border-input bg-background px-3 py-2 text-sm"><option value="">Select a ready document</option>{documents.filter((item) => item.processingStatus === "READY").map((item) => <option key={item.id} value={item.id}>{item.originalFilename}</option>)}</select></div><Button type="button" disabled={busy || !source} onClick={() => void act(() => decisionsApi.scan(projectId, source), "Scan queued. Results will appear after processing.")}>Scan document</Button></div>
        {!documents.some((item) => item.processingStatus === "READY") && <p className="mt-3 text-sm text-muted-foreground">No indexed PDFs are ready. Upload and process a text-based PDF first.</p>}
        {scans.length > 0 && <ul className="mt-5 space-y-2 text-sm">{scans.map((scan) => <li key={scan.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg bg-secondary p-3"><span>Scan {scan.status.toLowerCase()} · {scan.candidateCount} candidate(s){scan.lastErrorCode && ` · ${scan.lastErrorCode}`}</span>{scan.status === "FAILED" && <Button type="button" variant="outline" disabled={busy} onClick={() => void act(() => decisionsApi.retry(projectId, scan.id), "Scan retry queued.")}>Retry scan</Button>}</li>)}</ul>}
      </section>}

      <section aria-labelledby="suggestions-heading" className="space-y-4"><div><h2 id="suggestions-heading" className="text-xl font-semibold">Suggestions awaiting review</h2><p className="mt-1 text-sm text-muted-foreground">Generated from project PDFs. These are not confirmed decisions.</p></div>
        {suggestions.filter((item) => item.status === "PENDING").length === 0 ? <p className="rounded-xl border border-border bg-white p-5 text-sm text-muted-foreground">No pending suggestions. Scan a ready PDF or create a manual decision.</p> :
          <ul className="space-y-4">{suggestions.filter((item) => item.status === "PENDING").map((item) => <li key={item.id} className="rounded-xl border border-border bg-white p-5 shadow-sm"><div className="flex flex-wrap justify-between gap-2"><h3 className="text-lg font-semibold">{item.title}</h3><span className="rounded-full bg-amber-100 px-3 py-1 text-xs font-semibold text-amber-950">{item.classification === "UNCERTAIN" ? "Uncertain suggestion" : "Pending review"}</span></div><p className="mt-2 whitespace-pre-wrap break-words text-sm">{item.statement}</p><EvidenceList items={item.evidence} projectId={projectId} />{canReview && <div className="mt-4 flex flex-wrap gap-2"><Button type="button" disabled={busy} onClick={() => beginReview(item)}>Review and approve</Button><Button type="button" variant="outline" disabled={busy} onClick={() => void act(() => decisionsApi.reject(projectId, item.id, item.version, "Rejected by reviewer"), "Suggestion rejected.")}>Reject</Button></div>}</li>)}</ul>}
      </section>

      {canReview && review && <section aria-labelledby="review-heading" className="rounded-xl border-2 border-primary bg-white p-5 shadow-sm"><h2 id="review-heading" className="text-xl font-semibold">Review suggestion</h2><p className="mt-1 text-sm text-muted-foreground">Read the evidence above. Edit wording if needed. Approval requires a recent sign-in.</p>{active.filter((item) => possiblyRelated(review.title, item.title)).length > 0 && <p role="status" className="mt-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-950">Possibly related active decision(s): {active.filter((item) => possiblyRelated(review.title, item.title)).map((item) => item.title).join(", ")}. Compare them before confirming. This is a title-based hint, not an automatic duplicate decision.</p>}<form onSubmit={approve} className="mt-4 space-y-4"><TextFields prefix="review" title={reviewTitle} statement={reviewStatement} onTitle={setReviewTitle} onStatement={setReviewStatement} /><div><label htmlFor="review-replaces" className="block text-sm font-medium">Supersede an active decision (optional)</label><select id="review-replaces" value={reviewSupersedes} onChange={(event) => setReviewSupersedes(event.target.value)} className="mt-2 w-full rounded-lg border border-input bg-background px-3 py-2 text-sm"><option value="">Do not supersede</option>{active.map((item) => <option key={item.id} value={item.id}>{item.title}</option>)}</select></div><div className="flex gap-2"><Button type="submit" disabled={busy}>Confirm decision</Button><Button type="button" variant="outline" onClick={() => setReview(null)}>Cancel</Button></div></form></section>}

      <section aria-labelledby="decisions-heading" className="space-y-4"><h2 id="decisions-heading" className="text-xl font-semibold">Confirmed decision history</h2>{decisions.length === 0 ? <p className="rounded-xl border border-border bg-white p-5 text-sm text-muted-foreground">No confirmed decisions yet.</p> : <ul className="space-y-4">{decisions.map((item) => <li key={item.id} className="rounded-xl border border-border bg-white p-5 shadow-sm"><div className="flex flex-wrap justify-between gap-2"><h3 className="text-lg font-semibold">{item.title}</h3><span className="rounded-full bg-secondary px-3 py-1 text-xs font-semibold">{item.status}</span></div><p className="mt-2 whitespace-pre-wrap break-words text-sm">{item.statement}</p><p className="mt-3 text-xs font-medium text-muted-foreground">{item.origin === "MANUAL" ? "Manually recorded" : "Reviewed AI suggestion"}{historyLabel(item, decisions)} · {new Date(item.createdAt).toLocaleDateString()}</p><EvidenceList items={item.evidence} projectId={projectId} />{item.evidence.length === 0 && <p className="mt-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-950">No linked evidence. This was recorded by a person; verify the context with your team.</p>}{canReview && item.status === "ACTIVE" && <Button type="button" className="mt-4" variant="outline" onClick={() => { setReplace(item); setReplaceTitle(""); setReplaceStatement(""); }}>Supersede</Button>}</li>)}</ul>}</section>

      {canReview && replace && <section aria-labelledby="replace-heading" className="rounded-xl border-2 border-primary bg-white p-5"><h2 id="replace-heading" className="text-xl font-semibold">Replace “{replace.title}”</h2><p className="mt-1 text-sm text-muted-foreground">The previous decision stays in history as superseded. This replacement will be labeled manual and have no linked evidence.</p><form onSubmit={supersede} className="mt-4 space-y-4"><TextFields prefix="replace" title={replaceTitle} statement={replaceStatement} onTitle={setReplaceTitle} onStatement={setReplaceStatement} /><div className="flex gap-2"><Button type="submit" disabled={busy}>Save replacement</Button><Button type="button" variant="outline" onClick={() => setReplace(null)}>Cancel</Button></div></form></section>}

      {canReview && <section aria-labelledby="manual-heading" className="rounded-xl border border-border bg-white p-5 shadow-sm"><h2 id="manual-heading" className="text-xl font-semibold">Record a manual decision</h2><p className="mt-1 text-sm text-muted-foreground">Manual decisions can be saved without source evidence and will be labeled as such.</p><form onSubmit={createManual} className="mt-4 space-y-4"><TextFields prefix="manual" title={manualTitle} statement={manualStatement} onTitle={setManualTitle} onStatement={setManualStatement} /><Button type="submit" disabled={busy}>Create manual decision</Button></form></section>}
    </div>
  </ProjectWorkspace>;
}

function TextFields({ prefix, title, statement, onTitle, onStatement }: { prefix: string; title: string; statement: string; onTitle: (value: string) => void; onStatement: (value: string) => void }) {
  return <><div><label htmlFor={`${prefix}-title`} className="block text-sm font-medium">Title</label><input id={`${prefix}-title`} value={title} onChange={(event) => onTitle(event.target.value)} required minLength={3} maxLength={160} className="mt-2 w-full rounded-lg border border-input px-3 py-2 text-sm" /></div><div><label htmlFor={`${prefix}-statement`} className="block text-sm font-medium">Decision statement</label><textarea id={`${prefix}-statement`} value={statement} onChange={(event) => onStatement(event.target.value)} required minLength={10} maxLength={1200} rows={4} className="mt-2 w-full rounded-lg border border-input px-3 py-2 text-sm" /></div></>;
}

function EvidenceList({ items, projectId }: { items: DecisionEvidence[]; projectId: string }) {
  if (items.length === 0) return null;
  return <ul aria-label="Supporting evidence" className="mt-4 space-y-2">{items.map((item) => <li key={`${item.chunkId}-${item.pageNumber}`} className="rounded-lg bg-secondary p-3 text-sm">{item.sourceState === "AVAILABLE" ? <><Link href={`/projects/${projectId}/documents/${item.documentId}?page=${item.pageNumber}`} className="font-semibold text-primary hover:underline">Document page {item.pageNumber}</Link><p className="mt-2 whitespace-pre-wrap break-words text-xs">“{item.quote}”</p></> : <p className="font-medium">Source unavailable. This evidence cannot be checked.</p>}</li>)}</ul>;
}

function possiblyRelated(first: string, second: string) {
  const words = (text: string) => new Set(text.toLocaleLowerCase().match(/[\p{L}\p{N}]+/gu) ?? []);
  const left = words(first), right = words(second);
  if (left.size === 0 || right.size === 0) return false;
  let shared = 0;
  for (const word of left) if (right.has(word)) shared++;
  return shared / Math.min(left.size, right.size) >= 0.5;
}

function historyLabel(item: ProjectDecision, all: ProjectDecision[]) {
  const previous = item.supersedesId ? all.find((candidate) => candidate.id === item.supersedesId) : null;
  const replacement = all.find((candidate) => candidate.supersedesId === item.id);
  return `${item.supersedesId ? ` · Replaces: ${previous?.title ?? "an earlier decision"}` : ""}`
    + `${replacement ? ` · Replaced by: ${replacement.title}` : ""}`;
}
