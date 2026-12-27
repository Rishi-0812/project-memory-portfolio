"use client";

import { useState } from "react";
import Link from "next/link";
import { ArrowLeft, ArrowRight, FileText, Info } from "lucide-react";
import { useDemoProject } from "@/components/app-shell/app-shell";
import { EmptyState } from "@/components/empty-state";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { DocumentStatusBadge } from "@/components/documents/document-status-badge";
import { documentForProject } from "@/features/documents/mock-data";

export function DocumentDetail({ documentId }: { documentId: string }) {
  const { project } = useDemoProject();
  const [pageIndex, setPageIndex] = useState(0);
  const document = documentForProject(project.id, documentId);

  if (!document) return <div className="space-y-5"><Button variant="link" asChild><Link href="/documents"><ArrowLeft className="size-4" />Back to Documents</Link></Button><EmptyState title="Sample document unavailable" description="This document is not in the selected demo project. Switch back to its sample project or choose another document." /></div>;

  const safePageIndex = Math.min(pageIndex, Math.max(document.previewPages.length - 1, 0));
  const page = document.previewPages[safePageIndex];

  return <div className="space-y-5 sm:space-y-6">
    <div><Button variant="link" asChild className="mb-2 px-0"><Link href="/documents"><ArrowLeft className="size-4" />Back to Documents</Link></Button><p className="mb-2 text-xs font-semibold uppercase tracking-[0.12em] text-primary">Document detail · demo preview</p><h1 className="break-words text-[25px] font-bold tracking-tight sm:text-[28px]">{document.name}</h1><p className="mt-2 text-sm text-muted-foreground">Sample source text, indexing details, and decision context. No original file is stored.</p></div>

    <Card className="gap-0 rounded-xl border border-border bg-white p-5 shadow-sm ring-0 sm:p-6"><div className="flex flex-wrap items-start gap-4"><span className="flex size-10 shrink-0 items-center justify-center rounded-lg bg-secondary text-primary"><FileText className="size-5" aria-hidden="true" /></span><div className="min-w-0 flex-1"><h2 className="text-[17px] font-semibold">{document.title}</h2><p className="mt-1 text-sm text-muted-foreground">{document.kind}{document.pageCount ? ` · ${document.pageCount} pages` : ""} · {document.sizeLabel} · Sample entry by {document.uploadedBy} on {document.updatedLabel}</p></div><DocumentStatusBadge status={document.status} /><Button variant="outline" size="sm" disabled title="No original file exists in this demo">View original unavailable</Button></div></Card>

    <div className="grid gap-4 xl:grid-cols-[minmax(0,1.45fr)_minmax(280px,1fr)]">
      <section aria-labelledby="sample-preview-title"><Card className="h-full gap-0 rounded-xl border border-border bg-white p-5 shadow-sm ring-0 sm:p-6"><div className="flex flex-wrap items-baseline justify-between gap-2"><h2 id="sample-preview-title" className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">Sample document preview</h2>{page && <span className="text-xs font-semibold text-muted-foreground" role="status">Page {page.number} of {document.pageCount ?? document.previewPages.length} · illustrative</span>}</div>
        {page ? <><article className="mt-4 min-h-64 space-y-5 rounded-lg bg-[#fafafc] p-5 sm:p-7"><h3 className="text-xl font-bold">{page.heading}</h3><p className="text-sm leading-7">{page.before}</p>{page.highlight && <p className="rounded-lg bg-[#fff5de] p-4 text-sm leading-7">{page.highlight}</p>}<p className="text-sm leading-7">{page.after}</p></article><div className="mt-4 flex items-center justify-between gap-3"><Button variant="link" disabled={safePageIndex === 0} onClick={() => setPageIndex((index) => index - 1)} className="px-0"><ArrowLeft className="size-4" />Previous sample page</Button><Button variant="link" disabled={safePageIndex >= document.previewPages.length - 1} onClick={() => setPageIndex((index) => index + 1)} className="px-0">Next sample page<ArrowRight className="size-4" /></Button></div></>
          : <div className="mt-4"><EmptyState title="No sample text available" description={document.status === "processing" ? "This sample entry is marked processing. No searchable text is available in the preview." : "This sample entry is marked failed. No extracted text or retry action exists in the preview."} /></div>}
        <p className="mt-4 flex gap-2 text-xs text-muted-foreground"><Info className="size-4 shrink-0" aria-hidden="true" />This is illustrative text, not a PDF viewer or a verified citation.</p>
      </Card></section>

      <aside aria-label="Sample source intelligence"><Card className="gap-0 rounded-xl border border-border bg-white p-5 shadow-sm ring-0 sm:p-6"><h2 className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">Indexing status</h2><div className="mt-3"><DocumentStatusBadge status={document.status} /></div><p className="mt-3 text-sm text-foreground">{document.statusDetail}</p>{document.status === "ready" && <ul className="mt-3 space-y-1 text-sm text-foreground"><li>✓ Sample text available{document.pageCount ? ` · ${document.pageCount} pages in the fictional source` : ""}</li><li>✓ {document.chunkCount} illustrative searchable chunks</li><li>✓ Ready status is sample metadata</li></ul>}
        <div className="mt-7 border-t border-border pt-5"><h3 className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">Decisions found</h3>{document.suggestedDecision ? <><p className="mt-3 text-sm font-semibold">{document.suggestedDecision}</p><span className="mt-2 inline-flex rounded-full bg-[#fff5de] px-2.5 py-1 text-xs font-semibold text-[#855515]">Pending human review · sample</span><p className="mt-3 text-xs text-muted-foreground">No decision can be confirmed from this preview.</p></> : <p className="mt-3 text-sm text-muted-foreground">No sample decision suggestions for this document.</p>}</div>
        <div className="mt-7 border-t border-border pt-5"><h3 className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">Source traceability</h3><p className="mt-3 text-sm leading-6 text-muted-foreground">Future citations will open an authorized source at a referenced page or section. These excerpts are mock content and are not evidence.</p></div>
      </Card></aside>
    </div>
  </div>;
}
