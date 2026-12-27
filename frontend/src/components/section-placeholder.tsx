import Link from "next/link";
import { ArrowLeft, Construction } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";

export function SectionPlaceholder({ title, description }: { title: string; description: string }) {
  return <div className="space-y-6"><div><p className="mb-2 text-xs font-semibold uppercase tracking-[0.12em] text-primary">Project workspace</p><h1 className="text-[28px] font-bold tracking-tight">{title}</h1><p className="mt-2 text-sm text-muted-foreground">{description}</p></div><Card className="items-center gap-0 border border-border bg-white px-6 py-14 text-center shadow-sm ring-0"><span className="mb-4 flex size-12 items-center justify-center rounded-xl bg-secondary text-primary"><Construction className="size-6" aria-hidden="true" /></span><h2 className="text-lg font-semibold">This section is coming next</h2><p className="mt-2 max-w-md text-sm leading-6 text-muted-foreground">The navigation is ready, but this feature has not been implemented. No documents, answers, decisions, or permissions are being processed here.</p><Button variant="outline" asChild className="mt-5"><Link href="/"><ArrowLeft className="size-4" />Back to Overview</Link></Button></Card></div>;
}
