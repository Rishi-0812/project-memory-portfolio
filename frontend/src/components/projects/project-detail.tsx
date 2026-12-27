"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { useAuth } from "@/features/auth/auth-context";
import { projectsApi, projectError, type Project, type ProjectMember, type ProjectRole } from "@/features/projects/api";
import { ProjectGate, ProjectWorkspace } from "./project-workspace";

export function ProjectDetail({ projectId }: { projectId: string }) {
  return <ProjectGate><ProjectDetailContent projectId={projectId} /></ProjectGate>;
}

function ProjectDetailContent({ projectId }: { projectId: string }) {
  const router = useRouter();
  const { state } = useAuth();
  const [project, setProject] = useState<Project | null>(null);
  const [projects, setProjects] = useState<Project[]>([]);
  const [members, setMembers] = useState<ProjectMember[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [pending, setPending] = useState(false);
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [email, setEmail] = useState("");
  const [newRole, setNewRole] = useState<ProjectRole>("MEMBER");

  const load = useCallback(async () => {
    setLoading(true); setError("");
    try {
      const [all, selected, people] = await Promise.all([projectsApi.list(), projectsApi.read(projectId), projectsApi.members(projectId)]);
      setProjects(all); setProject(selected); setMembers(people);
      setName(selected.name); setDescription(selected.description);
    } catch (cause) { setProject(null); setError(projectError(cause)); }
    finally { setLoading(false); }
  }, [projectId]);
  useEffect(() => {
    let active = true;
    Promise.all([projectsApi.list(), projectsApi.read(projectId), projectsApi.members(projectId)])
      .then(([all, selected, people]) => {
        if (!active) return;
        setProjects(all); setProject(selected); setMembers(people);
        setName(selected.name); setDescription(selected.description);
      })
      .catch((cause) => { if (active) { setProject(null); setError(projectError(cause)); } })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [projectId]);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (pending || !name.trim()) return;
    setPending(true); setError(""); setNotice("");
    try {
      const updated = await projectsApi.update(projectId, name.trim(), description.trim());
      setProject(updated); setProjects((items) => items.map((item) => item.id === updated.id ? updated : item));
      setNotice("Project details saved.");
    } catch (cause) { setError(projectError(cause)); }
    finally { setPending(false); }
  }

  async function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (pending || !email.trim()) return;
    setPending(true); setError(""); setNotice("");
    try {
      const added = await projectsApi.addMember(projectId, email.trim(), newRole);
      setMembers((items) => [...items, added]); setEmail(""); setNotice("Member added.");
    } catch (cause) { setError(projectError(cause)); }
    finally { setPending(false); }
  }

  async function changeRole(member: ProjectMember, role: ProjectRole) {
    if (pending || role === member.role) return;
    setPending(true); setError(""); setNotice("");
    try {
      const updated = await projectsApi.changeRole(projectId, member.userId, role);
      setMembers((items) => items.map((item) => item.userId === updated.userId ? updated : item));
      if (state.status === "authenticated" && state.user.id === updated.userId) {
        setProject((current) => current ? { ...current, role: updated.role } : current);
      }
      setNotice("Member role updated.");
    } catch (cause) { setError(projectError(cause)); }
    finally { setPending(false); }
  }

  async function remove(member: ProjectMember) {
    if (pending || !window.confirm(`Remove ${member.email} from this project?`)) return;
    setPending(true); setError(""); setNotice("");
    try {
      await projectsApi.removeMember(projectId, member.userId);
      if (state.status === "authenticated" && state.user.id === member.userId) {
        router.replace("/projects");
        return;
      }
      setMembers((items) => items.filter((item) => item.userId !== member.userId));
      setNotice("Member removed.");
    } catch (cause) { setError(projectError(cause)); }
    finally { setPending(false); }
  }

  const owner = project?.role === "OWNER";
  return <ProjectWorkspace projects={projects} selectedId={projectId}>
    <Link href="/projects" className="text-sm font-semibold text-primary hover:underline">← All projects</Link>
    {loading ? <p role="status" className="mt-8 rounded-xl border bg-white p-6">Loading project…</p> : !project ? <div className="mt-8 rounded-xl border bg-white p-6"><h1 className="text-xl font-semibold">Project unavailable</h1><p role="alert" className="mt-2 text-sm text-muted-foreground">{error || "This project is unavailable."}</p><Button className="mt-4" onClick={() => void load()}>Retry</Button></div> : <>
      <div className="mb-8 mt-5"><p className="text-xs font-semibold uppercase tracking-widest text-primary">Real project</p><div className="mt-2 flex flex-wrap items-center gap-3"><h1 className="text-3xl font-semibold tracking-tight">{project.name}</h1><span className="rounded-full bg-secondary px-3 py-1 text-xs font-semibold text-secondary-foreground">{project.role}</span></div><p className="mt-2 text-sm text-muted-foreground">{project.description || "No description yet."}</p></div>
      <Link href={`/projects/${projectId}/documents`} className="mb-6 inline-flex rounded-lg border border-primary px-4 py-2 text-sm font-semibold text-primary hover:bg-secondary">Open real documents →</Link>
      {error && <p role="alert" className="mb-5 rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive">{error}</p>}
      {notice && <p role="status" className="mb-5 rounded-lg bg-secondary p-3 text-sm text-secondary-foreground">{notice}</p>}
      <div className="grid gap-6 xl:grid-cols-2">
        <section aria-labelledby="members-heading" className="rounded-xl border border-border bg-white p-5 shadow-sm">
          <h2 id="members-heading" className="text-lg font-semibold">Members</h2><p className="mt-1 text-sm text-muted-foreground">Only people in this project can see this list.</p>
          <ul className="mt-5 divide-y divide-border">{members.map((member) => <li key={member.userId} className="flex flex-wrap items-center justify-between gap-3 py-3"><div className="min-w-0"><p className="break-all text-sm font-medium">{member.email}</p><p className="text-xs text-muted-foreground">{member.role}</p></div>{owner && <div className="flex items-center gap-2"><label className="sr-only" htmlFor={`role-${member.userId}`}>Role for {member.email}</label><select id={`role-${member.userId}`} value={member.role} onChange={(event) => void changeRole(member, event.target.value as ProjectRole)} disabled={pending} className="rounded-lg border border-input bg-white px-2 py-1.5 text-sm"><option value="OWNER">OWNER</option><option value="MEMBER">MEMBER</option><option value="VIEWER">VIEWER</option></select><Button type="button" variant="destructive" disabled={pending} onClick={() => void remove(member)}>Remove</Button></div>}</li>)}</ul>
          {owner && <form onSubmit={add} className="mt-5 space-y-3 border-t border-border pt-5"><h3 className="font-semibold">Add a verified account</h3><p className="text-xs text-muted-foreground">Member changes require a sign-in within the past 10 minutes.</p><label htmlFor="member-email" className="block text-sm font-medium">Account email</label><input id="member-email" type="email" required value={email} onChange={(event) => setEmail(event.target.value)} className="w-full rounded-lg border border-input px-3 py-2 text-sm" /><label htmlFor="new-member-role" className="block text-sm font-medium">Role</label><select id="new-member-role" value={newRole} onChange={(event) => setNewRole(event.target.value as ProjectRole)} className="w-full rounded-lg border border-input bg-white px-3 py-2 text-sm"><option value="MEMBER">MEMBER</option><option value="VIEWER">VIEWER</option><option value="OWNER">OWNER</option></select><Button type="submit" disabled={pending || !email.trim()}>{pending ? "Adding…" : "Add member"}</Button></form>}
        </section>
        <section aria-labelledby="details-heading" className="h-fit rounded-xl border border-border bg-white p-5 shadow-sm"><h2 id="details-heading" className="text-lg font-semibold">Project details</h2>{owner ? <form onSubmit={save} className="mt-5 space-y-4"><div><label htmlFor="detail-name" className="block text-sm font-medium">Name</label><input id="detail-name" value={name} onChange={(event) => setName(event.target.value)} required maxLength={120} className="mt-1 w-full rounded-lg border border-input px-3 py-2 text-sm" /></div><div><label htmlFor="detail-description" className="block text-sm font-medium">Description</label><textarea id="detail-description" value={description} onChange={(event) => setDescription(event.target.value)} maxLength={1000} rows={4} className="mt-1 w-full rounded-lg border border-input px-3 py-2 text-sm" /></div><Button type="submit" disabled={pending || !name.trim()}>{pending ? "Saving…" : "Save details"}</Button></form> : <p className="mt-3 text-sm text-muted-foreground">Only owners can change project details or members.</p>}</section>
      </div>
    </>}
  </ProjectWorkspace>;
}
