import { ApiError, apiRequest, authApi } from "@/features/auth/api";

export type ProjectRole = "OWNER" | "MEMBER" | "VIEWER";
export type Project = { id: string; name: string; description: string; role: ProjectRole; createdAt: string; updatedAt: string };
export type ProjectMember = { userId: string; email: string; role: ProjectRole; joinedAt: string };

async function write<T>(path: string, method: "POST" | "PATCH" | "DELETE", body?: unknown): Promise<T> {
  const token = await authApi.csrf();
  return apiRequest<T>(path, {
    method,
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    headers: { "X-CSRF-TOKEN": token },
  });
}

export const projectsApi = {
  list: () => apiRequest<Project[]>("/api/projects"),
  create: (name: string, description: string) => write<Project>("/api/projects", "POST", { name, description }),
  read: (id: string) => apiRequest<Project>(`/api/projects/${encodeURIComponent(id)}`),
  update: (id: string, name: string, description: string) =>
    write<Project>(`/api/projects/${encodeURIComponent(id)}`, "PATCH", { name, description }),
  members: (id: string) => apiRequest<ProjectMember[]>(`/api/projects/${encodeURIComponent(id)}/members`),
  addMember: (id: string, email: string, role: ProjectRole) =>
    write<ProjectMember>(`/api/projects/${encodeURIComponent(id)}/members`, "POST", { email, role }),
  changeRole: (id: string, userId: string, role: ProjectRole) =>
    write<ProjectMember>(`/api/projects/${encodeURIComponent(id)}/members/${encodeURIComponent(userId)}`, "PATCH", { role }),
  removeMember: (id: string, userId: string) =>
    write<void>(`/api/projects/${encodeURIComponent(id)}/members/${encodeURIComponent(userId)}`, "DELETE"),
};

export function projectError(error: unknown): string {
  if (!(error instanceof ApiError) || error.status === 0) return "Could not reach the project service. Try again.";
  if (error.status === 401) return "Your session expired. Sign in again.";
  if (error.status === 429) return "Too many project changes. Try again later.";
  if (error.code === "reauth_required") return "Sign in again before changing project members.";
  if (error.code === "last_owner") return "A project must keep at least one owner.";
  if (error.code === "membership_exists") return "That account is already a member.";
  if (error.code === "eligible_user_not_found") return "No eligible verified account was found.";
  if (error.status === 403) return "You do not have permission for this change.";
  if (error.status === 404) return "This project is unavailable or you no longer have access.";
  if (error.status === 400) return "Check the details and try again.";
  if (error.status === 409) return "This change conflicts with the current project state. Refresh and try again.";
  return "The project service is temporarily unavailable. Try again.";
}
