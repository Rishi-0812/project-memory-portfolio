"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { ProjectGate, ProjectWorkspace } from "./project-workspace";
import { projectsApi, projectError, type Project } from "@/features/projects/api";

export function ProjectsHome() {
  return <ProjectGate><ProjectsHomeContent /></ProjectGate>;
}

function ProjectsHomeContent() {
  const [projects, setProjects] = useState<Project[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [pending, setPending] = useState(false);
  const [notice, setNotice] = useState("");

  const load = useCallback(async () => {
    setLoading(true); setError("");
    try { setProjects(await projectsApi.list()); }
    catch (cause) { setError(projectError(cause)); }
    finally { setLoading(false); }
  }, []);
  useEffect(() => {
    let active = true;
    projectsApi.list().then((items) => { if (active) setProjects(items); })
      .catch((cause) => { if (active) setError(projectError(cause)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, []);

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !name.trim()) return;
    setPending(true); setError(""); setNotice("");
    try {
      const created = await projectsApi.create(name.trim(), description.trim());
      setProjects((current) => [...current, created]);
      setName(""); setDescription(""); setNotice(`Created ${created.name}.`);
    } catch (cause) { setError(projectError(cause)); }
    finally { setPending(false); }
  }

  return <ProjectWorkspace projects={projects}>
    <div className="mb-8"><p className="text-xs font-semibold uppercase tracking-widest text-primary">Workspace</p><h1 className="mt-2 text-3xl font-semibold tracking-tight">My projects</h1><p className="mt-2 text-sm text-muted-foreground">Projects where your verified account is a member.</p></div>
    {error && <p role="alert" className="mb-5 rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive">{error} <button type="button" onClick={() => void load()} className="ml-2 font-semibold underline">Retry</button></p>}
    {notice && <p role="status" className="mb-5 rounded-lg bg-secondary p-3 text-sm text-secondary-foreground">{notice}</p>}
    <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_340px]">
      <section aria-label="Your projects" className="space-y-3">
        {loading ? <p role="status" className="rounded-xl border bg-white p-6">Loading projects…</p> : projects.length === 0 ? <div className="rounded-xl border bg-white p-8"><h2 className="text-lg font-semibold">No projects yet</h2><p className="mt-2 text-sm text-muted-foreground">Create your first project to start a real workspace.</p></div> : projects.map((project) =>
          <Link key={project.id} href={`/projects/${project.id}`} className="block rounded-xl border border-border bg-white p-5 shadow-sm transition-colors hover:border-primary">
            <div className="flex items-start justify-between gap-3"><h2 className="font-semibold text-foreground">{project.name}</h2><span className="rounded-full bg-secondary px-2 py-1 text-xs font-semibold text-secondary-foreground">{project.role}</span></div>
            <p className="mt-2 line-clamp-2 text-sm text-muted-foreground">{project.description || "No description yet."}</p>
          </Link>)}
      </section>
      <section aria-labelledby="create-project-heading" className="h-fit rounded-xl border border-border bg-white p-5 shadow-sm">
        <h2 id="create-project-heading" className="text-lg font-semibold">Create a project</h2>
        <p className="mt-1 text-sm text-muted-foreground">You become its first owner.</p>
        <form onSubmit={create} className="mt-5 space-y-4">
          <div><label htmlFor="project-name" className="block text-sm font-medium">Project name</label><input id="project-name" value={name} onChange={(event) => setName(event.target.value)} required maxLength={120} className="mt-1 w-full rounded-lg border border-input px-3 py-2 text-sm" /></div>
          <div><label htmlFor="project-description" className="block text-sm font-medium">Description</label><textarea id="project-description" value={description} onChange={(event) => setDescription(event.target.value)} maxLength={1000} rows={4} className="mt-1 w-full rounded-lg border border-input px-3 py-2 text-sm" /></div>
          <Button type="submit" disabled={pending || !name.trim()} className="h-10 w-full">{pending ? "Creating…" : "Create project"}</Button>
        </form>
      </section>
    </div>
  </ProjectWorkspace>;
}
