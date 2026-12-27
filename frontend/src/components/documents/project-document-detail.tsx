"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { ProjectGate, ProjectWorkspace } from "@/components/projects/project-workspace";
import { documentsApi, documentError, type ProjectDocument } from "@/features/documents/api";
import { projectsApi, type Project } from "@/features/projects/api";

export function ProjectDocumentDetail({ projectId, documentId, referencedPage }: { projectId: string; documentId: string; referencedPage?: number }) {
  return <ProjectGate><Content projectId={projectId} documentId={documentId} referencedPage={referencedPage} /></ProjectGate>;
}

function Content({ projectId, documentId, referencedPage }: { projectId: string; documentId: string; referencedPage?: number }) {
  const [projects, setProjects] = useState<Project[]>([]);
  const [item, setItem] = useState<ProjectDocument | null>(null);
  const [project, setProject] = useState<Project | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    Promise.all([projectsApi.list(), projectsApi.read(projectId), documentsApi.read(projectId, documentId)])
      .then(([all, selected, document]) => { if (active) { setProjects(all); setProject(selected); setItem(document); } })
      .catch((cause) => { if (active) setError(documentError(cause)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [projectId, documentId]);

  useEffect(() => {
    if (item?.processingStatus !== "PENDING" && item?.processingStatus !== "PROCESSING") return;
    const timer = window.setInterval(() => {
      void documentsApi.read(projectId, documentId).then(setItem).catch(() => {
        setError("Could not refresh processing status. Refresh the page to try again.");
      });
    }, 5000);
    return () => window.clearInterval(timer);
  }, [projectId, documentId, item?.processingStatus]);

  async function retry() {
    if (!item || busy) return;
    setBusy(true); setError(""); setNotice("");
    try {
      setItem(await documentsApi.retry(projectId, item.id));
      setNotice("Processing queued again.");
    } catch (cause) { setError(documentError(cause)); }
    finally { setBusy(false); }
  }

  async function download() {
    if (!item) return;
    setError(""); setNotice("");
    try {
      const blob = await documentsApi.download(projectId, item.id);
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement("a");
      anchor.href = url; anchor.download = item.originalFilename; anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 60_000);
      setNotice("Download started.");
    } catch (cause) { setError(documentError(cause)); }
  }

  return <ProjectWorkspace projects={projects} selectedId={projectId}>
    <Link href={`/projects/${projectId}/documents`} className="text-sm font-semibold text-primary hover:underline">← All project documents</Link>
    {loading ? <p role="status" className="mt-7 rounded-xl border bg-white p-6">Loading document…</p> : !item ? <p role="alert" className="mt-7 rounded-xl border bg-white p-6">{error || "Document unavailable."}</p> : <section className="mt-7 rounded-xl border border-border bg-white p-6 shadow-sm">
      <p className="text-xs font-semibold uppercase tracking-widest text-primary">Real project PDF</p>
      <h1 className="mt-2 break-all text-2xl font-semibold">{item.originalFilename}</h1>
      {referencedPage && <p role="note" className="mt-4 rounded-lg bg-secondary p-3 text-sm">Citation refers to page {referencedPage} of the original PDF. Download the file and inspect that page to verify the answer.</p>}
      <dl className="mt-6 grid gap-4 text-sm sm:grid-cols-2">
        <div><dt className="font-medium">Size</dt><dd>{item.sizeBytes.toLocaleString()} bytes</dd></div>
        <div><dt className="font-medium">Type</dt><dd>{item.contentType}</dd></div>
        <div><dt className="font-medium">Uploaded</dt><dd>{new Date(item.createdAt).toLocaleString()}</dd></div>
        <div><dt className="font-medium">Uploader account ID</dt><dd className="break-all">{item.uploadedBy}</dd></div>
        <div><dt className="font-medium">Text processing</dt><dd role="status">{item.processingStatus === "NO_TEXT" ? "No extractable text (OCR is not available)" : item.processingStatus === "READY" ? "Ready for future search" : item.processingStatus.toLowerCase()}</dd></div>
      </dl>
      <Button className="mt-7" onClick={() => void download()}>Download original PDF</Button>
      {(project?.role === "OWNER" || project?.role === "MEMBER") && item.processingStatus === "FAILED" && item.retryEligible && <Button className="ml-3 mt-7" variant="outline" disabled={busy} onClick={() => void retry()}>Retry processing</Button>}
      {error && <p role="alert" className="mt-4 text-sm text-destructive">{error}</p>}
      {notice && <p role="status" className="mt-4 text-sm">{notice}</p>}
    </section>}
  </ProjectWorkspace>;
}
