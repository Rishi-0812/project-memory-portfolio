import { Suspense } from "react";
import { ProjectAsk } from "@/components/ask/project-ask";

export default function Page({ params }: { params: Promise<{ projectId: string }> }) {
  return <Suspense fallback={<main role="status" className="mx-auto max-w-6xl px-4 py-12">Loading Ask Project…</main>}>
    <AskRoute params={params} />
  </Suspense>;
}

async function AskRoute({ params }: { params: Promise<{ projectId: string }> }) {
  const { projectId } = await params;
  return <ProjectAsk projectId={projectId} />;
}
