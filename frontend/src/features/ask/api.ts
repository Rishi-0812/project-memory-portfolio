import { ApiError, apiRequest, authApi } from "@/features/auth/api";

export type AskCitation = {
  documentId: string;
  filename: string;
  pageNumber: number;
  chunkId: string;
  citationRef: string;
  quote: string;
};

export type AskResult = {
  state: "ANSWERED" | "INSUFFICIENT_EVIDENCE";
  message: string;
  indexing: boolean;
  segments: { text: string; citations: AskCitation[] }[];
};

export const askApi = {
  ask: async (projectId: string, question: string) => {
    const token = await authApi.csrf();
    return apiRequest<AskResult>(`/api/projects/${encodeURIComponent(projectId)}/ask`, {
      method: "POST", body: JSON.stringify({ question }), headers: { "X-CSRF-TOKEN": token },
    });
  },
};

export function askError(cause: unknown): string {
  if (!(cause instanceof ApiError) || cause.status === 0) return "Could not reach Ask Project. Try again.";
  if (cause.status === 401) return "Your session expired. Sign in again.";
  if (cause.status === 403) return "Your security token expired or project access was removed. Refresh and try again.";
  if (cause.status === 404) return "This project is unavailable.";
  if (cause.status === 429) return "Too many questions. Wait a few minutes and try again.";
  if (cause.status === 400) return "Enter a question of 3 to 500 characters.";
  if (cause.status === 409) return "The project evidence changed while answering. Ask again.";
  if (cause.status === 502) return "The answer could not be verified against its citations. Try again.";
  if (cause.status === 504) return "The local model took too long. Try again later.";
  return "Ask Project is temporarily unavailable. Your documents remain available.";
}
