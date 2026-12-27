"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { ProjectGate, ProjectWorkspace } from "@/components/projects/project-workspace";
import { documentsApi, documentError, type ProjectDocument } from "@/features/documents/api";
import { projectsApi, projectError, type Project } from "@/features/projects/api";

const MAX_BYTES = 20 * 1024 * 1024;

export function ProjectDocuments({ projectId }: { projectId: string }) {
  return <ProjectGate><ProjectDocumentsContent projectId={projectId} /></ProjectGate>;
}

function ProjectDocumentsContent({ projectId }: { projectId: string }) {
  const [projects, setProjects] = useState<Project[]>([]);
  const [project, setProject] = useState<Project | null>(null);
  const [documents, setDocuments] = useState<ProjectDocument[]>([]);
  const [file, setFile] = useState<File | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const load = useCallback(async () => {
    setLoading(true); setError("");
    try {
      const [all, selected, items] = await Promise.all([
        projectsApi.list(), projectsApi.read(projectId), documentsApi.list(projectId),
      ]);
      setProjects(all); setProject(selected); setDocuments(items);
    } catch (cause) { setProject(null); setError(projectError(cause)); }
    finally { setLoading(false); }
  }, [projectId]);

  useEffect(() => {
    let active = true;
    Promise.all([projectsApi.list(), projectsApi.read(projectId), documentsApi.list(projectId)])
      .then(([all, selected, items]) => {
        if (active) { setProjects(all); setProject(selected); setDocuments(items); }
      })
      .catch((cause) => { if (active) { setProject(null); setError(projectError(cause)); } })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [projectId]);

  useEffect(() => {
    if (!documents.some((item) => item.processingStatus === "PENDING" || item.processingStatus === "PROCESSING")) return;
    const timer = window.setInterval(() => {
      void documentsApi.list(projectId).then(setDocuments).catch(() => {
        setError("Could not refresh processing status. Use Refresh to try again.");
      });
    }, 5000);
    return () => window.clearInterval(timer);
  }, [projectId, documents]);

  function choose(candidate: File | null) {
    setFile(null); setError(""); setNotice("");
    if (!candidate) return;
    if (!candidate.name.toLowerCase().endsWith(".pdf") || candidate.type !== "application/pdf") {
      setError("Choose a PDF file."); return;
    }
    if (candidate.size === 0 || candidate.size > MAX_BYTES) {
      setError("Choose a non-empty PDF no larger than 20 MiB."); return;
    }
    setFile(candidate);
  }

  async function upload(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!file || busy) return;
    setBusy(true); setError(""); setNotice("");
    try {
      const created = await documentsApi.upload(projectId, file);
      setDocuments((items) => [created, ...items]);
      setFile(null);
      const input = document.getElementById("project-pdf") as HTMLInputElement | null;
      if (input) input.value = "";
      setNotice("PDF uploaded. Only project members can access it.");
    } catch (cause) { setError(documentError(cause)); }
    finally { setBusy(false); }
  }

  async function download(item: ProjectDocument) {
    if (busy) return;
    setBusy(true); setError(""); setNotice("");
    try {
      const blob = await documentsApi.download(projectId, item.id);
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement("a");
      anchor.href = url; anchor.download = item.originalFilename;
      anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 60_000);
      setNotice(`Download started for ${item.originalFilename}.`);
    } catch (cause) { setError(documentError(cause)); }
    finally { setBusy(false); }
  }

  async function remove(item: ProjectDocument) {
    if (busy || !window.confirm(`Request deletion of ${item.originalFilename}? Access ends immediately; cleanup may take longer.`)) return;
    setBusy(true); setError(""); setNotice("");
    try {
      await documentsApi.delete(projectId, item.id);
      setDocuments((items) => items.filter((entry) => entry.id !== item.id));
      setNotice("Deletion requested. Access has ended; private-file cleanup may still be pending.");
    } catch (cause) { setError(documentError(cause)); }
    finally { setBusy(false); }
  }

  async function retry(item: ProjectDocument) {
    if (busy) return;
    setBusy(true); setError(""); setNotice("");
    try {
      const queued = await documentsApi.retry(projectId, item.id);
      setDocuments((items) => items.map((entry) => entry.id === item.id ? queued : entry));
      setNotice(`Processing queued again for ${item.originalFilename}.`);
    } catch (cause) { setError(documentError(cause)); }
    finally { setBusy(false); }
  }

  const mayUpload = project?.role === "OWNER" || project?.role === "MEMBER";
  return <ProjectWorkspace projects={projects} selectedId={projectId}>
    <Link href={`/projects/${projectId}`} className="text-sm font-semibold text-primary hover:underline">← Project details</Link>
    <div className="mb-7 mt-5"><p className="text-xs font-semibold uppercase tracking-widest text-primary">Real project documents</p><h1 className="mt-2 text-3xl font-semibold tracking-tight">{project?.name ?? "Project"} documents</h1><p className="mt-2 text-sm text-muted-foreground">Private PDFs available only to current project members. Text processing prepares future search; AI search is not available yet.</p></div>
    {loading ? <p role="status" className="rounded-xl border bg-white p-6">Loading documents…</p> : !project ? <div className="rounded-xl border bg-white p-6"><p role="alert">{error || "Project unavailable."}</p><Button className="mt-4" onClick={() => void load()}>Retry</Button></div> : <>
      {error && <p role="alert" className="mb-5 rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive">{error}</p>}
      {notice && <p role="status" className="mb-5 rounded-lg bg-secondary p-3 text-sm text-secondary-foreground">{notice}</p>}
      {mayUpload && <form onSubmit={upload} className="mb-7 rounded-xl border border-border bg-white p-5 shadow-sm">
        <h2 className="text-lg font-semibold">Upload a PDF</h2>
        <p className="mt-1 text-sm text-muted-foreground">Maximum 20 MiB. The server checks file content and permissions again.</p>
        <label htmlFor="project-pdf" className="mt-4 block text-sm font-medium">PDF file</label>
        <input id="project-pdf" type="file" accept=".pdf,application/pdf" onChange={(event) => choose(event.target.files?.[0] ?? null)} className="mt-2 block w-full rounded-lg border border-input p-2 text-sm file:mr-3 file:rounded file:border-0 file:bg-secondary file:px-3 file:py-1 file:text-secondary-foreground" />
        {file && <p role="status" className="mt-2 text-sm">Selected: {file.name} ({formatBytes(file.size)})</p>}
        <Button type="submit" className="mt-4" disabled={!file || busy}>{busy ? "Working…" : "Upload PDF"}</Button>
      </form>}
      <section aria-labelledby="document-list-heading" className="rounded-xl border border-border bg-white p-5 shadow-sm">
        <div className="flex items-center justify-between gap-3"><h2 id="document-list-heading" className="text-lg font-semibold">Documents</h2><Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>Refresh</Button></div>
        {documents.length === 0 ? <p className="mt-4 text-sm text-muted-foreground">No PDFs have been uploaded to this project yet.</p> : <ul className="mt-4 divide-y divide-border">{documents.map((item) => <li key={item.id} className="flex flex-wrap items-center justify-between gap-4 py-4">
          <div className="min-w-0"><Link href={`/projects/${projectId}/documents/${item.id}`} className="break-all text-sm font-semibold text-primary hover:underline">{item.originalFilename}</Link><p className="mt-1 text-xs text-muted-foreground">{formatBytes(item.sizeBytes)} · Uploaded {new Date(item.createdAt).toLocaleDateString()}</p><p className="mt-1 text-xs font-medium" role="status">Processing: {statusLabel(item.processingStatus)}</p></div>
          <div className="flex flex-wrap gap-2"><Button type="button" variant="outline" disabled={busy} onClick={() => void download(item)}>Download</Button>{mayUpload && item.processingStatus === "FAILED" && item.retryEligible && <Button type="button" variant="outline" disabled={busy} onClick={() => void retry(item)}>Retry processing</Button>}{project.role === "OWNER" && <Button type="button" variant="destructive" disabled={busy} onClick={() => void remove(item)}>Delete</Button>}</div>
        </li>)}</ul>}
      </section>
    </>}
  </ProjectWorkspace>;
}

function statusLabel(status: ProjectDocument["processingStatus"]) {
  switch (status) {
    case "PENDING": return "Pending";
    case "PROCESSING": return "Processing";
    case "READY": return "Ready for future search";
    case "NO_TEXT": return "No extractable text (OCR is not available)";
    case "FAILED": return "Failed";
  }
}

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} bytes`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KiB`;
  return `${(bytes / 1024 / 1024).toFixed(2)} MiB`;
}
