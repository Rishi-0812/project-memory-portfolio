"use client";

import { useState } from "react";
import Link from "next/link";
import { ArrowRight, FileText, Search } from "lucide-react";
import { useDemoProject } from "@/components/app-shell/app-shell";
import { EmptyState } from "@/components/empty-state";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { DocumentStatusBadge } from "@/components/documents/document-status-badge";
import { UploadPreview } from "@/components/documents/upload-preview";
import { documentsForProject, type DocumentStatus } from "@/features/documents/mock-data";

type StatusFilter = DocumentStatus | "all";
type SortOrder = "newest" | "oldest" | "name";

export function DocumentsPage() {
  const { project } = useDemoProject();
  const [query, setQuery] = useState("");
  const [status, setStatus] = useState<StatusFilter>("all");
  const [sort, setSort] = useState<SortOrder>("newest");
  const documents = documentsForProject(project.id);
  const filtered = documents.filter((document) =>
    (status === "all" || document.status === status) &&
    `${document.name} ${document.title}`.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase()),
  ).sort((a, b) => sort === "name" ? a.name.localeCompare(b.name)
    : sort === "oldest" ? a.updatedAt.localeCompare(b.updatedAt) : b.updatedAt.localeCompare(a.updatedAt));

  function clearFilters() { setQuery(""); setStatus("all"); setSort("newest"); }

  return <div className="space-y-5 sm:space-y-6">
    <div>
      <p className="mb-2 text-xs font-semibold uppercase tracking-[0.12em] text-primary">Documents · demo preview</p>
      <h1 className="text-[25px] font-bold tracking-tight sm:text-[28px]">Project documents</h1>
      <p className="mt-2 text-sm text-muted-foreground">Keep a source of truth organized, searchable, and ready for your team. Everything below is sample data.</p>
    </div>

    <Card className="gap-0 rounded-xl border border-border bg-white p-5 shadow-sm ring-0 sm:p-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div><h2 className="text-[17px] font-semibold">Add knowledge to this project</h2><p className="mt-1 text-sm text-muted-foreground">PDF, Markdown, and TXT uploads are planned for a future backend phase.</p></div>
        <UploadPreview />
      </div>
    </Card>

    <Card className="gap-0 rounded-xl border border-border bg-white p-4 shadow-sm ring-0 sm:p-5">
      <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_auto_auto]">
        <div className="relative"><label htmlFor="document-search" className="sr-only">Search sample documents</label><Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true" /><input id="document-search" type="search" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Search documents by name..." className="h-10 w-full rounded-lg border border-input bg-background pl-10 pr-3 text-sm outline-none placeholder:text-muted-foreground focus-visible:ring-2 focus-visible:ring-ring" /></div>
        <div><label htmlFor="document-status" className="sr-only">Filter by status</label><select id="document-status" value={status} onChange={(event) => setStatus(event.target.value as StatusFilter)} className="h-10 w-full rounded-lg border border-input bg-white px-3 text-sm font-medium text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"><option value="all">Status: All</option><option value="ready">Ready</option><option value="processing">Processing</option><option value="failed">Failed</option></select></div>
        <div><label htmlFor="document-sort" className="sr-only">Sort documents</label><select id="document-sort" value={sort} onChange={(event) => setSort(event.target.value as SortOrder)} className="h-10 w-full rounded-lg border border-input bg-white px-3 text-sm font-medium text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"><option value="newest">Newest first</option><option value="oldest">Oldest first</option><option value="name">Name A–Z</option></select></div>
      </div>
    </Card>

    <section aria-labelledby="document-library-title">
      <Card className="gap-0 rounded-xl border border-border bg-white p-4 shadow-sm ring-0 sm:p-5">
        <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2"><h2 id="document-library-title" className="text-[17px] font-semibold">All documents <span className="ml-2 text-sm text-muted-foreground">{documents.length}</span></h2><p className="text-xs text-muted-foreground" role="status">Showing {filtered.length} of {documents.length} sample documents</p></div>
        {documents.length === 0 ? <EmptyState title="No sample documents in this project" description="This demo project has an empty library. The upload preview cannot add files." />
          : filtered.length === 0 ? <div className="rounded-xl border border-dashed border-border py-5"><EmptyState title="No matching sample documents" description="Try a different search or status filter." /><div className="mt-3 text-center"><Button variant="outline" onClick={clearFilters}>Clear filters</Button></div></div>
          : <><div className="hidden grid-cols-[minmax(0,1fr)_7rem_7rem_5rem] gap-4 border-b border-border pb-2 text-[11px] font-semibold uppercase tracking-wide text-muted-foreground md:grid"><span>Document</span><span>Status</span><span>Updated</span><span>Action</span></div>
            <ul>{filtered.map((document) => <li key={document.id} className="grid gap-3 border-b border-border py-4 last:border-b-0 sm:grid-cols-[minmax(0,1fr)_auto] sm:items-center md:grid-cols-[minmax(0,1fr)_7rem_7rem_5rem] md:gap-4">
              <div className="flex min-w-0 gap-3"><span className="flex size-9 shrink-0 items-center justify-center rounded-lg bg-secondary text-primary"><FileText className="size-[18px]" aria-hidden="true" /></span><div className="min-w-0"><h3 className="truncate text-sm font-semibold">{document.name}</h3><p className="mt-1 text-xs text-muted-foreground">{document.kind} · {document.chunkCount ? `${document.chunkCount} sample chunks` : document.statusDetail} · {document.uploadedBy}</p></div></div>
              <div><DocumentStatusBadge status={document.status} /></div>
              <span className="text-xs text-muted-foreground">{document.updatedLabel}</span>
              <Button variant="outline" size="sm" asChild className="justify-self-start"><Link href={`/documents/${document.id}`} aria-label={`Open sample document ${document.name}`}>Open<ArrowRight className="size-3.5" aria-hidden="true" /></Link></Button>
            </li>)}</ul></>}
      </Card>
    </section>
  </div>;
}
