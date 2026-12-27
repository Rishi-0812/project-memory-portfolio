"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { ProjectGate, ProjectWorkspace } from "@/components/projects/project-workspace";
import { projectsApi, projectError, type Project } from "@/features/projects/api";
import { searchApi, searchError, type SearchResult } from "@/features/search/api";

export function ProjectSearch({ projectId }: { projectId: string }) {
  return <ProjectGate><ProjectSearchContent key={projectId} projectId={projectId} /></ProjectGate>;
}

function ProjectSearchContent({ projectId }: { projectId: string }) {
  const [projects, setProjects] = useState<Project[]>([]);
  const [project, setProject] = useState<Project | null>(null);
  const [query, setQuery] = useState("");
  const [result, setResult] = useState<SearchResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [searching, setSearching] = useState(false);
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
    if (searching || query.trim().length < 3 || query.trim().length > 500) return;
    setSearching(true); setError(""); setResult(null);
    try { setResult(await searchApi.search(projectId, query.trim())); }
    catch (cause) { setError(searchError(cause)); }
    finally { setSearching(false); }
  }

  if (loading) return <main role="status" className="mx-auto max-w-6xl px-4 py-12">Loading project…</main>;
  if (!project) return <main className="mx-auto max-w-6xl px-4 py-12"><p role="alert">{error || "Project unavailable."}</p><Link href="/projects" className="text-primary underline">Back to projects</Link></main>;

  return <ProjectWorkspace projects={projects} selectedId={projectId}>
    <div className="max-w-3xl space-y-6">
      <div>
        <p className="text-xs font-semibold uppercase tracking-widest text-primary">Real project evidence</p>
        <h1 className="mt-2 text-3xl font-semibold tracking-tight">Search {project.name}</h1>
        <p className="mt-2 text-sm text-muted-foreground">Find passages in processed PDFs. These are source snippets, not AI-generated answers.</p>
      </div>
      <form onSubmit={(event) => void submit(event)} className="rounded-xl border border-border bg-white p-5 shadow-sm">
        <label htmlFor="evidence-query" className="block text-sm font-semibold">Search question or phrase</label>
        <textarea id="evidence-query" value={query} onChange={(event) => setQuery(event.target.value)}
          minLength={3} maxLength={500} rows={3} required
          className="mt-2 w-full rounded-lg border border-input bg-background px-3 py-2 text-sm focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          placeholder="What evidence discusses the release plan?" />
        <div className="mt-3 flex items-center justify-between gap-3">
          <span className="text-xs text-muted-foreground">Only documents in this project are searched.</span>
          <Button type="submit" disabled={searching || query.trim().length < 3}>{searching ? "Searching…" : "Search evidence"}</Button>
        </div>
      </form>
      {searching && <p role="status">Searching indexed passages…</p>}
      {error && <p role="alert" className="rounded-lg border border-destructive/30 bg-destructive/5 p-4 text-sm text-destructive">{error}</p>}
      {result && <section aria-label="Search results" className="space-y-4">
        <h2 className="text-xl font-semibold">Evidence results</h2>
        {result.pendingDocuments > 0 && <p role="status" className="rounded-lg bg-secondary p-3 text-sm">{result.pendingDocuments} document(s) are still being indexed. Results may grow.</p>}
        {result.state === "FAILED" && <p role="status" className="rounded-lg bg-secondary p-3 text-sm">Embedding failed for available text. Project members can retry after the cooldown.</p>}
        {result.state === "NO_DOCUMENTS" && <p role="status">No processed, searchable PDFs are available yet.</p>}
        {result.hits.length === 0 && result.state === "READY" && <p role="status">No matching passages found. Try a different phrase.</p>}
        <ol className="space-y-4">
          {result.hits.map((hit) => <li key={hit.chunkId} className="rounded-xl border border-border bg-white p-5 shadow-sm">
            <Link href={`/projects/${projectId}/documents/${hit.documentId}`} className="font-semibold text-primary hover:underline">{hit.filename}, page {hit.pageNumber}</Link>
            <p className="mt-3 whitespace-pre-wrap break-words text-sm leading-6 text-foreground">{hit.snippet}</p>
            <p className="mt-3 text-xs text-muted-foreground">Source chunk {hit.chunkId}</p>
          </li>)}
        </ol>
      </section>}
    </div>
  </ProjectWorkspace>;
}
