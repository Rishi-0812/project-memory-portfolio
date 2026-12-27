"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, type ReactNode } from "react";
import { FileText, FolderKanban, Search, Sparkles, UserRound, ClipboardCheck } from "lucide-react";
import { useAuth } from "@/features/auth/auth-context";
import type { Project } from "@/features/projects/api";
import { Button } from "@/components/ui/button";

export function ProjectGate({ children }: { children: ReactNode }) {
  const { state, refresh } = useAuth();
  const router = useRouter();
  useEffect(() => { if (state.status === "anonymous") router.replace("/login"); }, [state.status, router]);
  if (state.status === "loading" || state.status === "anonymous") return <StatePage title="Checking your session" message="Please wait while we confirm your sign-in." />;
  if (state.status === "error") return <StatePage title="Session unavailable" message="We could not confirm your sign-in." action={<Button onClick={() => void refresh()}>Retry</Button>} />;
  return children;
}

function StatePage({ title, message, action }: { title: string; message: string; action?: ReactNode }) {
  return <main className="mx-auto max-w-xl px-4 py-24 text-center"><h1 className="text-2xl font-semibold">{title}</h1><p role="status" className="mt-3 text-muted-foreground">{message}</p><div className="mt-5">{action}</div></main>;
}

export function ProjectWorkspace({ projects, selectedId, children }: { projects: Project[]; selectedId?: string; children: ReactNode }) {
  const router = useRouter();
  const selector = (id: string) => <div className="space-y-2">
    <label htmlFor={id} className="text-xs font-semibold uppercase tracking-wide text-slate-300">Current project</label>
    <select id={id} value={selectedId ?? ""} onChange={(event) => router.push(event.target.value ? `/projects/${event.target.value}` : "/projects")}
      className="w-full rounded-lg border border-white/20 bg-[#273454] px-3 py-2.5 text-sm text-white">
      <option value="">All projects</option>
      {projects.map((project) => <option key={project.id} value={project.id}>{project.name}</option>)}
    </select>
  </div>;
  const nav = <nav aria-label="Project navigation" className="mt-7 space-y-2">
    <Link href="/projects" className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-slate-100 hover:bg-white/10"><FolderKanban className="size-4" aria-hidden="true" /> My projects</Link>
    {selectedId && <Link href={`/projects/${selectedId}/documents`} className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-slate-100 hover:bg-white/10"><FileText className="size-4" aria-hidden="true" /> Documents</Link>}
    {selectedId && <Link href={`/projects/${selectedId}/search`} className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-slate-100 hover:bg-white/10"><Search className="size-4" aria-hidden="true" /> Search evidence</Link>}
    {selectedId && <Link href={`/projects/${selectedId}/ask`} className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-slate-100 hover:bg-white/10"><Sparkles className="size-4" aria-hidden="true" /> Ask Project</Link>}
    {selectedId && <Link href={`/projects/${selectedId}/decisions`} className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-slate-100 hover:bg-white/10"><ClipboardCheck className="size-4" aria-hidden="true" /> Decisions</Link>}
    <Link href="/dashboard" className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-slate-100 hover:bg-white/10"><UserRound className="size-4" aria-hidden="true" /> Account</Link>
  </nav>;
  return <>
    <a href="#main-content" className="sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:not-sr-only focus:rounded-md focus:bg-white focus:px-4 focus:py-2 focus:font-semibold">Skip to main content</a>
    <div className="min-h-screen lg:flex">
      <aside className="hidden w-[242px] shrink-0 bg-sidebar p-4 text-white lg:block">
        <Link href="/projects" className="mb-9 flex items-center gap-3 text-lg font-bold"><span className="rounded-lg bg-primary p-2"><Sparkles className="size-5" aria-hidden="true" /></span>Project Memory</Link>
        {selector("desktop-project-selector")}{nav}
        <p className="mt-10 rounded-lg bg-white/10 p-3 text-xs leading-5 text-slate-200">Real project data from your signed-in account.</p>
      </aside>
      <div className="min-w-0 flex-1">
        <header className="flex flex-wrap items-center justify-between gap-3 border-b border-border bg-white px-4 py-4 sm:px-8">
          <Link href="/projects" className="font-semibold text-foreground lg:hidden">Project Memory</Link>
          <span className="hidden text-sm font-semibold text-foreground lg:inline">Project workspace</span>
          <span className="rounded-full bg-secondary px-3 py-1 text-xs font-semibold text-secondary-foreground">Live projects</span>
          <Link href="/dashboard" className="text-sm font-semibold text-primary hover:underline">Account</Link>
        </header>
        <div className="border-b border-border bg-sidebar px-4 py-3 text-white lg:hidden">{selector("mobile-project-selector")}<div className="flex flex-wrap gap-5">{nav}</div></div>
        <main id="main-content" className="mx-auto max-w-6xl px-4 py-8 sm:px-8">{children}</main>
      </div>
    </div>
  </>;
}
