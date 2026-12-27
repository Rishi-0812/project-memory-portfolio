import { Suspense } from "react";
import { ProjectDocuments } from "@/components/documents/project-documents";

export default function Page({ params }: { params: Promise<{ projectId: string }> }) {
  return <Suspense fallback={<main className="mx-auto max-w-6xl px-4 py-12" role="status">Loading documents…</main>}>
    <DocumentsRoute params={params} />
  </Suspense>;
}

async function DocumentsRoute({ params }: { params: Promise<{ projectId: string }> }) {
  const { projectId } = await params;
  return <ProjectDocuments projectId={projectId} />;
}
