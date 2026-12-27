"use client";

import { createContext, useContext, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { Bell, ChevronDown, ChevronsUpDown, Menu, Sparkles } from "lucide-react";
import { mockProjects, type MockProject } from "@/features/overview/mock-data";
import { navigation, settingsNavigation } from "@/lib/navigation";
import { cn } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { DropdownMenu, DropdownMenuContent, DropdownMenuLabel, DropdownMenuRadioGroup, DropdownMenuRadioItem, DropdownMenuSeparator, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Sheet, SheetContent, SheetHeader, SheetTitle, SheetTrigger } from "@/components/ui/sheet";

const ProjectContext = createContext<{
  project: MockProject;
  setProjectId: (id: string) => void;
} | null>(null);

export function useDemoProject() {
  const context = useContext(ProjectContext);
  if (!context) throw new Error("useDemoProject must be used inside AppShell");
  return context;
}

function ProjectSelector({ project, onSelect }: { project: MockProject; onSelect: (id: string) => void }) {
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <button className="flex w-full items-center gap-3 rounded-lg border border-white/10 bg-white/5 p-2.5 text-left text-white transition-colors hover:bg-white/10" aria-label={`Select demo project. Current project: ${project.name}`}>
          <span className="flex size-9 shrink-0 items-center justify-center rounded-md bg-[#6376d9] text-sm font-semibold">{project.initials}</span>
          <span className="min-w-0 flex-1">
            <span className="block truncate text-sm font-semibold">{project.name}</span>
            <span className="block text-xs text-slate-400">Demo project</span>
          </span>
          <ChevronsUpDown className="size-4 text-slate-400" aria-hidden="true" />
        </button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" className="w-56">
        <DropdownMenuLabel>Switch demo project</DropdownMenuLabel>
        <DropdownMenuSeparator />
        <DropdownMenuRadioGroup value={project.id} onValueChange={onSelect}>
          {mockProjects.map((item) => (
          <DropdownMenuRadioItem key={item.id} value={item.id}>
            <span className="flex size-6 items-center justify-center rounded bg-secondary text-xs font-semibold text-secondary-foreground">{item.initials}</span>
            {item.name}
          </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

function Sidebar({ project, onSelect, onNavigate }: { project: MockProject; onSelect: (id: string) => void; onNavigate?: () => void }) {
  const pathname = usePathname();
  const navLink = (item: (typeof navigation)[number] | typeof settingsNavigation) => {
    const Icon = item.icon;
    const active = pathname === item.href || (item.href === "/documents" && pathname.startsWith("/documents/"));
    return (
      <Link key={item.href} href={item.href} onClick={onNavigate} aria-current={active ? "page" : undefined}
        className={cn("flex h-10 items-center gap-3 rounded-lg px-3 text-sm font-medium transition-colors hover:bg-white/10 hover:text-white", active ? "bg-[#29345a] text-white" : "text-slate-300")}>
        <Icon className={cn("size-[18px]", active ? "text-[#a8b5ff]" : "text-slate-400")} aria-hidden="true" />
        {item.label}
      </Link>
    );
  };

  return (
    <div className="flex h-full flex-col bg-sidebar px-3 pb-5 text-sidebar-foreground">
      <div className="flex h-[74px] items-center gap-3 px-2">
        <span className="flex size-9 items-center justify-center rounded-lg bg-[#4b60cf] text-white"><Sparkles className="size-5" aria-hidden="true" /></span>
        <span className="text-[17px] font-bold tracking-tight text-white">Project Memory</span>
      </div>
      <div className="mt-3 px-1"><ProjectSelector project={project} onSelect={onSelect} /></div>
      <div className="mt-8 px-4 text-[11px] font-semibold uppercase tracking-[0.12em] text-slate-400">Workspace</div>
      <nav aria-label="Main navigation" className="mt-3 flex flex-col gap-1">{navigation.map(navLink)}</nav>
      <div className="mt-auto border-t border-white/10 pt-4">
        {navLink(settingsNavigation)}
        <div className="mt-4 flex items-center gap-3 px-2">
          <span className="flex size-9 items-center justify-center rounded-full bg-[#425075] text-sm font-semibold text-white">DM</span>
          <span className="min-w-0 flex-1">
            <span className="block truncate text-sm font-medium text-white">Demo Member</span>
            <span className="block text-xs text-slate-400">Sample {project.sampleRole.toLowerCase()} label</span>
          </span>
          <ChevronDown className="size-4 text-slate-500" aria-hidden="true" />
        </div>
      </div>
    </div>
  );
}

export function AppShell({ children }: { children: React.ReactNode }) {
  const [projectId, setProjectId] = useState(mockProjects[0].id);
  const [mobileOpen, setMobileOpen] = useState(false);
  const project = mockProjects.find((item) => item.id === projectId) ?? mockProjects[0];
  const pathname = usePathname();
  const section = [...navigation, settingsNavigation].find((item) => item.href === pathname)?.label ?? (pathname.startsWith("/documents/") ? "Documents" : "Overview");

  return (
    <ProjectContext.Provider value={{ project, setProjectId }}>
      <a href="#main-content" className="sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:not-sr-only focus:rounded-md focus:bg-white focus:px-4 focus:py-2 focus:text-sm focus:font-semibold focus:text-foreground focus:shadow-lg">Skip to main content</a>
      <div className="min-h-screen lg:flex">
        <aside className="sticky top-0 hidden h-screen w-[242px] shrink-0 lg:block"><Sidebar project={project} onSelect={setProjectId} /></aside>
        <div className="min-w-0 flex-1">
          <header className="sticky top-0 z-30 flex h-[74px] items-center gap-3 border-b border-border bg-white/95 px-4 backdrop-blur sm:px-7 lg:px-10">
            <Sheet open={mobileOpen} onOpenChange={setMobileOpen}>
              <SheetTrigger asChild>
                <Button variant="ghost" size="icon" aria-label="Open navigation" className="lg:hidden"><Menu className="size-5" /></Button>
              </SheetTrigger>
              <SheetContent side="left" showCloseButton={false} className="w-[270px] border-0 bg-sidebar p-0">
                <SheetHeader className="sr-only"><SheetTitle>Project navigation</SheetTitle></SheetHeader>
                <Sidebar project={project} onSelect={setProjectId} onNavigate={() => setMobileOpen(false)} />
              </SheetContent>
            </Sheet>
            <div className="min-w-0 flex-1 truncate text-sm text-muted-foreground">
              <span className="hidden sm:inline">{project.name}</span><span className="hidden px-2 text-slate-300 sm:inline">/</span><span className="font-semibold text-foreground">{section}</span>
            </div>
            <span className="inline-flex shrink-0 rounded-full bg-[#eef1fc] px-2.5 py-1 text-xs font-semibold text-[#465cc8]"><span className="sm:hidden">Demo</span><span className="hidden sm:inline">Demo preview</span></span>
            <Link href="/projects" className="shrink-0 text-xs font-semibold text-primary hover:underline sm:text-sm">My projects</Link>
            <Link href="/dashboard" className="shrink-0 text-xs font-semibold text-primary hover:underline sm:text-sm">Account</Link>
            <span className="flex size-9 items-center justify-center rounded-lg text-slate-500" aria-label="Notifications are not available in this preview"><Bell className="size-[19px]" aria-hidden="true" /></span>
            <span className="flex size-8 items-center justify-center rounded-full bg-[#e5e9f7] text-xs font-semibold text-[#465cc8]" aria-label="Demo member avatar">DM</span>
          </header>
          <main id="main-content" className="mx-auto w-full max-w-[1440px] px-4 py-7 sm:px-7 lg:px-10 lg:py-9">{children}</main>
        </div>
      </div>
    </ProjectContext.Provider>
  );
}
