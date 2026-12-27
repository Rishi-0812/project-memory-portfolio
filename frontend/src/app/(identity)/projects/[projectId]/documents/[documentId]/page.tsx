import { Suspense } from "react";
import { ProjectDocumentDetail } from "@/components/documents/project-document-detail";

export default function Page({ params, searchParams }: { params: Promise<{ projectId: string; documentId: string }>; searchParams: Promise<{ page?: string }> }) {
  return <Suspense fallback={<main className="mx-auto max-w-6xl px-4 py-12" role="status">Loading document…</main>}>
    <DocumentRoute params={params} searchParams={searchParams} />
  </Suspense>;
}

async function DocumentRoute({ params, searchParams }: { params: Promise<{ projectId: string; documentId: string }>; searchParams: Promise<{ page?: string }> }) {
  const { projectId, documentId } = await params;
  const page = Number((await searchParams).page);
  return <ProjectDocumentDetail projectId={projectId} documentId={documentId} referencedPage={Number.isSafeInteger(page) && page > 0 ? page : undefined} />;
}
