import { Suspense } from "react";
import { ProjectDetail } from "@/components/projects/project-detail";

export default function Page({ params }: { params: Promise<{ projectId: string }> }) {
  return <Suspense fallback={<main className="mx-auto max-w-6xl px-4 py-12" role="status">Loading project…</main>}>
    <ProjectRoute params={params} />
  </Suspense>;
}

async function ProjectRoute({ params }: { params: Promise<{ projectId: string }> }) {
  const { projectId } = await params;
  return <ProjectDetail projectId={projectId} />;
}
