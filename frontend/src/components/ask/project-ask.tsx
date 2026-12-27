"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { ProjectGate, ProjectWorkspace } from "@/components/projects/project-workspace";
import { projectsApi, projectError, type Project } from "@/features/projects/api";
import { askApi, askError, type AskResult } from "@/features/ask/api";

export function ProjectAsk({ projectId }: { projectId: string }) {
  return <ProjectGate><Content key={projectId} projectId={projectId} /></ProjectGate>;
}

function Content({ projectId }: { projectId: string }) {
  const [projects, setProjects] = useState<Project[]>([]);
  const [project, setProject] = useState<Project | null>(null);
  const [question, setQuestion] = useState("");
  const [askedQuestion, setAskedQuestion] = useState("");
  const [result, setResult] = useState<AskResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    Promise.all([projectsApi.list(), projectsApi.read(projectId)])
      .then(([all, selected]) => { if (active) { setProjects(all); setProject(selected); } })
      .catch((cause) => { if (active) setError(projectError(cause)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [projectId]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (asking || question.trim().length < 3 || question.trim().length > 500) return;
    setAsking(true); setError(""); setResult(null); setAskedQuestion(question.trim());
    try { setResult(await askApi.ask(projectId, question.trim())); }
    catch (cause) { setError(askError(cause)); }
    finally { setAsking(false); }
  }

  if (loading) return <main role="status" className="mx-auto max-w-6xl px-4 py-12">Loading project…</main>;
  if (!project) return <main className="mx-auto max-w-6xl px-4 py-12"><p role="alert">{error || "Project unavailable."}</p><Link href="/projects" className="text-primary underline">Back to projects</Link></main>;

  return <ProjectWorkspace projects={projects} selectedId={projectId}>
    <div className="max-w-3xl space-y-6">
      <div>
        <p className="text-xs font-semibold uppercase tracking-widest text-primary">Real project documents</p>
        <h1 className="mt-2 text-3xl font-semibold tracking-tight">Ask {project.name}</h1>
        <p className="mt-2 text-sm text-muted-foreground">Ask about indexed PDFs. Answers are AI generated and may be wrong. Check every cited source.</p>
      </div>
      <form onSubmit={(event) => void submit(event)} className="rounded-xl border border-border bg-white p-5 shadow-sm">
        <label htmlFor="ask-question" className="block text-sm font-semibold">Your question</label>
        <textarea id="ask-question" value={question} onChange={(event) => setQuestion(event.target.value)} disabled={asking}
          minLength={3} maxLength={500} rows={3} required
          className="mt-2 w-full rounded-lg border border-input bg-background px-3 py-2 text-sm focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          placeholder="What does the project plan say about the release date?" />
        <div className="mt-3 flex flex-wrap items-center justify-between gap-3">
          <span className="text-xs text-muted-foreground">10 questions per 10 minutes. No conversation is saved.</span>
          <Button type="submit" disabled={asking || question.trim().length < 3}>{asking ? "Finding an answer…" : "Ask Project"}</Button>
        </div>
      </form>
      {asking && <p role="status">Searching project evidence and checking the answer…</p>}
      {error && <p role="alert" className="rounded-lg border border-destructive/30 bg-destructive/5 p-4 text-sm text-destructive">{error}</p>}
      {result && <section aria-label="Ask Project result" className="space-y-4">
        <p className="text-sm text-muted-foreground">Question: {askedQuestion}</p>
        <h2 className="text-xl font-semibold">{result.state === "ANSWERED" ? "Answer with evidence" : "Not enough evidence"}</h2>
        {result.state === "INSUFFICIENT_EVIDENCE" ? <p role="status" className="rounded-xl border border-border bg-white p-5">{result.message}</p> :
          <ol className="space-y-4">{result.segments.map((segment, index) => <li key={index} className="rounded-xl border border-border bg-white p-5 shadow-sm">
            <p className="whitespace-pre-wrap break-words text-sm leading-6">{segment.text}</p>
            <ul className="mt-4 space-y-3">{segment.citations.map((citation) => <li key={`${citation.chunkId}-${citation.citationRef}`} className="rounded-lg bg-secondary p-3 text-sm">
              <Link href={`/projects/${projectId}/documents/${citation.documentId}?page=${citation.pageNumber}`} className="font-semibold text-primary hover:underline">{citation.filename}, page {citation.pageNumber}</Link>
              <p className="mt-2 whitespace-pre-wrap break-words text-xs leading-5">“{citation.quote}”</p>
            </li>)}</ul>
          </li>)}</ol>}
        {result.indexing && <p role="status" className="text-sm text-muted-foreground">Some PDFs are still indexing, so the available evidence may change.</p>}
      </section>}
    </div>
  </ProjectWorkspace>;
}
