import { ApiError, apiRequest, authApi } from "@/features/auth/api";

export type DecisionEvidence = {
  documentId: string; chunkId: string; pageNumber: number;
  quote: string | null; sourceState: "AVAILABLE" | "UNAVAILABLE";
};
export type DecisionScan = {
  id: string; documentId: string;
  status: "PENDING" | "PROCESSING" | "COMPLETE" | "FAILED" | "CANCELLED";
  lastErrorCode: string | null; candidateCount: number; createdAt: string;
};
export type DecisionSuggestion = {
  id: string; documentId: string; title: string; statement: string;
  classification: "DECISION" | "UNCERTAIN";
  status: "PENDING" | "APPROVED" | "REJECTED" | "STALE";
  version: number; createdAt: string; evidence: DecisionEvidence[];
};
export type ProjectDecision = {
  id: string; title: string; statement: string; origin: "SUGGESTION" | "MANUAL";
  status: "ACTIVE" | "SUPERSEDED"; supersedesId: string | null;
  createdAt: string; evidence: DecisionEvidence[];
};

const base = (projectId: string) => `/api/projects/${encodeURIComponent(projectId)}`;
async function write<T>(path: string, body?: unknown): Promise<T> {
  const token = await authApi.csrf();
  return apiRequest<T>(path, {
    method: "POST", headers: { "X-CSRF-TOKEN": token },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
}

export const decisionsApi = {
  scans: (projectId: string) => apiRequest<DecisionScan[]>(`${base(projectId)}/decision-scans`),
  suggestions: (projectId: string) => apiRequest<DecisionSuggestion[]>(`${base(projectId)}/decision-suggestions`),
  decisions: (projectId: string) => apiRequest<ProjectDecision[]>(`${base(projectId)}/decisions`),
  scan: (projectId: string, documentId: string) => write<DecisionScan>(
    `${base(projectId)}/documents/${encodeURIComponent(documentId)}/decision-scan`),
  retry: (projectId: string, jobId: string) => write<DecisionScan>(
    `${base(projectId)}/decision-scans/${encodeURIComponent(jobId)}/retry`),
  approve: (projectId: string, suggestionId: string, version: number,
    title: string, statement: string, supersedesId: string | null) => write<{ id: string }>(
      `${base(projectId)}/decision-suggestions/${encodeURIComponent(suggestionId)}/approve`,
      { version, title, statement, supersedesId }),
  reject: (projectId: string, suggestionId: string, version: number, reason: string) => write<void>(
    `${base(projectId)}/decision-suggestions/${encodeURIComponent(suggestionId)}/reject`,
    { version, reason }),
  manual: (projectId: string, title: string, statement: string) => write<{ id: string }>(
    `${base(projectId)}/decisions`, { title, statement }),
  supersede: (projectId: string, id: string, title: string, statement: string) => write<{ id: string }>(
    `${base(projectId)}/decisions/${encodeURIComponent(id)}/supersede`, { title, statement }),
};

export function decisionError(cause: unknown): string {
  if (!(cause instanceof ApiError) || cause.status === 0) return "Could not reach Decisions. Try again.";
  if (cause.status === 401) return "Your session expired. Sign in again.";
  if (cause.code === "reauth_required") return "Sign in again before approving or superseding a decision.";
  if (cause.status === 403) return "You do not have permission for this decision action.";
  if (cause.status === 404) return "This project or decision is unavailable.";
  if (cause.status === 409) return "The suggestion, decision, or source changed. Refresh and review again.";
  if (cause.status === 429) return "Too many scan or retry requests. Wait and try again.";
  if (cause.status === 400) return "Check the title, statement, and evidence details.";
  return "Decisions are temporarily unavailable. Your documents remain available.";
}
