import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";

export default function Page() {
  return <div className="space-y-6">
    <div>
      <p className="mb-2 text-xs font-semibold uppercase tracking-[0.12em] text-primary">Fictional demo workspace</p>
      <h1 className="text-[28px] font-bold tracking-tight">Ask Project preview</h1>
      <p className="mt-2 text-sm text-muted-foreground">This public preview does not use your project documents or generate an answer.</p>
    </div>
    <Card className="gap-3 border border-border bg-white px-6 py-10 shadow-sm ring-0">
      <h2 className="text-lg font-semibold">Ask inside a real project</h2>
      <p className="max-w-xl text-sm leading-6 text-muted-foreground">Sign in, open a project, and choose Ask Project in its workspace. The real feature searches that project’s indexed PDFs and returns answers with source citations.</p>
      <Button asChild className="w-fit"><Link href="/projects">Open real projects</Link></Button>
    </Card>
  </div>;
}
