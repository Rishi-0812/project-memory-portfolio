"use client";

import Link from "next/link";
import { ArrowRight, CheckCircle2, Clock3, FileText, MessageSquareText, Plus, Scale, Sparkles, UploadCloud } from "lucide-react";
import { useDemoProject } from "@/components/app-shell/app-shell";
import { EmptyState } from "@/components/empty-state";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";

const cardClass = "gap-0 rounded-xl border border-border bg-white py-0 shadow-[0_1px_3px_rgba(17,24,39,0.03)] ring-0";

function SectionHeading({ id, title, subtitle, href, linkLabel }: { id: string; title: string; subtitle: string; href: string; linkLabel: string }) {
  return <div className="flex flex-wrap items-start justify-between gap-3"><div><h2 id={id} className="text-[17px] font-semibold tracking-tight">{title}</h2><p className="mt-1 text-sm text-muted-foreground">{subtitle}</p></div><Link href={href} className="inline-flex items-center gap-1.5 text-sm font-semibold text-primary hover:underline">{linkLabel}<ArrowRight className="size-4" aria-hidden="true" /></Link></div>;
}

export function OverviewPage() {
  const { project } = useDemoProject();
  const stats = [
    { label: "Documents", value: project.documentCount.toString(), note: "In this project", icon: FileText, color: "bg-[#eef2ff] text-[#4f63ce]" },
    { label: "Needs review", value: project.reviewCount.toString(), note: "Decision suggestions", icon: Clock3, color: "bg-[#fff4e5] text-[#d58719]" },
    { label: "Verified decisions", value: project.activeDecisionCount.toString(), note: "Active decisions", icon: CheckCircle2, color: "bg-[#e8f7ef] text-[#249366]" },
    { label: "Last indexed", value: project.lastIndexed, note: "Sample processing date", icon: Sparkles, color: "bg-[#f2edff] text-[#8561bd]" },
  ];

  return <div className="space-y-8">
    <div className="flex flex-wrap items-start justify-between gap-5">
      <div><p className="mb-2 text-xs font-semibold uppercase tracking-[0.12em] text-primary">Project overview</p><h1 className="text-[25px] font-bold tracking-tight sm:text-[28px]">Good morning. Here&apos;s your project.</h1><p className="mt-2 text-sm text-muted-foreground">A sample view of project knowledge, decisions, and what needs attention.</p></div>
      <div className="flex flex-wrap gap-2.5"><Button variant="outline" size="lg" asChild className="h-9 rounded-lg px-3.5"><Link href="/documents"><UploadCloud className="size-4" />Documents preview</Link></Button><Button size="lg" asChild className="h-9 rounded-lg px-3.5"><Link href="/ask-project"><MessageSquareText className="size-4" />Ask Project preview</Link></Button></div>
    </div>

    <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Project metrics">{stats.map(({ label, value, note, icon: Icon, color }) => <Card key={label} className={`${cardClass} min-h-[144px] p-5`}><div className="flex items-start justify-between gap-2"><span className="text-sm font-medium text-muted-foreground">{label}</span><span className={`flex size-9 items-center justify-center rounded-lg ${color}`}><Icon className="size-[18px]" aria-hidden="true" /></span></div><div className="mt-2 text-[29px] font-bold leading-tight tracking-tight">{value}</div><p className="mt-1 text-xs text-muted-foreground">{note}</p></Card>)}</div>

    <section aria-labelledby="review-title"><div className="mb-4 flex flex-wrap items-center justify-between gap-3"><div className="flex items-center gap-2.5"><h2 id="review-title" className="text-lg font-semibold tracking-tight">Needs your review</h2><span className="rounded-full bg-[#fff2df] px-2 py-0.5 text-xs font-semibold text-[#854e14]">{project.reviewCount}</span></div><Link href="/decisions" className="inline-flex items-center gap-1.5 text-sm font-semibold text-primary hover:underline">View decisions preview<ArrowRight className="size-4" aria-hidden="true" /></Link></div>
      <Card className={cardClass}>{project.decisions.length === 0 ? <div className="p-4"><EmptyState title="No suggestions to review" description="This demo project has no suggested decisions. Human review will be added in a later phase." /></div> : project.decisions.map((decision, index) => <div key={decision.id} className={`flex flex-col gap-3 px-5 py-4 sm:flex-row sm:items-center sm:justify-between sm:px-6 ${index > 0 ? "border-t border-border" : ""}`}><div className="flex min-w-0 gap-3"><span className="mt-0.5 flex size-9 shrink-0 items-center justify-center rounded-lg bg-[#fff5e7] text-[#c8892b]"><Scale className="size-[17px]" aria-hidden="true" /></span><div className="min-w-0"><div className="flex flex-wrap items-center gap-2"><h3 className="text-sm font-semibold">{decision.title}</h3><span className="rounded-full bg-[#fff4e4] px-2 py-0.5 text-[11px] font-semibold text-[#854e14]">PENDING · sample</span></div><p className="mt-1 line-clamp-1 text-sm text-muted-foreground">{decision.excerpt}</p><p className="mt-1.5 text-xs text-muted-foreground">From {decision.source} <span className="mx-1 text-slate-300">·</span> {decision.date}</p></div></div><Button variant="outline" size="sm" asChild className="self-start sm:self-auto"><Link href="/decisions">Decisions preview<ArrowRight className="size-3.5" /></Link></Button></div>)}</Card>
    </section>

    <div className="grid gap-5 xl:grid-cols-2"><section aria-labelledby="documents-title"><Card className={`${cardClass} h-full p-5 sm:p-6`}><SectionHeading id="documents-title" title="Recent documents" subtitle="Sample project documents" href="/documents" linkLabel="View documents preview" /><div className="mt-5">{project.documents.length === 0 ? <EmptyState title="No documents yet" description="Documents added to this project will appear here." action={{ label: "Go to Documents preview", href: "/documents" }} /> : project.documents.map((document, index) => <div key={document.name} className={`flex items-center gap-3 py-3 ${index > 0 ? "border-t border-border" : ""}`}><span className="flex size-9 shrink-0 items-center justify-center rounded-lg bg-[#eef1fc] text-primary"><FileText className="size-[18px]" aria-hidden="true" /></span><div className="min-w-0 flex-1"><p className="truncate text-sm font-semibold">{document.name}</p><p className="mt-0.5 text-xs text-muted-foreground">{document.detail}</p></div><span className="shrink-0 text-xs text-muted-foreground">{document.date}</span></div>)}</div></Card></section>
      <section aria-labelledby="activity-title"><Card className={`${cardClass} h-full p-5 sm:p-6`}><SectionHeading id="activity-title" title="Recent activity" subtitle="Illustrative events, not live activity" href="/activity" linkLabel="View activity preview" /><div className="mt-5">{project.activity.length === 0 ? <EmptyState title="No activity yet" description="Recent project actions will appear here when those features are built." /> : project.activity.map((item, index) => <div key={`${item.action}-${item.time}`} className={`flex gap-3 py-3 ${index > 0 ? "border-t border-border" : ""}`}><span className="mt-1 flex size-2.5 shrink-0 rounded-full bg-[#6d81dc] ring-4 ring-[#eef1fc]" /><div className="min-w-0 flex-1"><p className="text-sm font-semibold">{item.action}</p><p className="mt-0.5 truncate text-xs text-muted-foreground">{item.detail}</p></div><span className="shrink-0 text-xs text-muted-foreground">{item.time}</span></div>)}</div></Card></section></div>
    <div className="flex items-center gap-2 rounded-lg border border-[#dce3fa] bg-[#f0f3fd] px-4 py-3 text-sm text-[#4053aa]"><Plus className="size-4 shrink-0" aria-hidden="true" /><p>Preview only: all counts, documents, decisions, and activity shown here are mock data.</p></div>
  </div>;
}
