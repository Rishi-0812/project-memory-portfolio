import { Suspense } from "react";
import { ProjectSearch } from "@/components/search/project-search";

export default function Page({ params }: { params: Promise<{ projectId: string }> }) {
  return <Suspense fallback={<main role="status" className="mx-auto max-w-6xl px-4 py-12">Loading search…</main>}>
    <SearchRoute params={params} />
  </Suspense>;
}

async function SearchRoute({ params }: { params: Promise<{ projectId: string }> }) {
  const { projectId } = await params;
  return <ProjectSearch projectId={projectId} />;
}
