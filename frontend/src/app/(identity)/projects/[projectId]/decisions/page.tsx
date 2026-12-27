import { ProjectDecisions } from "@/components/decisions/project-decisions";

export default async function Page({ params }: { params: Promise<{ projectId: string }> }) {
  const { projectId } = await params;
  return <ProjectDecisions projectId={projectId} />;
}
