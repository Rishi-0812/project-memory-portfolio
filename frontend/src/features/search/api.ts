import { ApiError, apiRequest, authApi } from "@/features/auth/api";

export type SearchHit = {
  documentId: string;
  filename: string;
  pageNumber: number;
  chunkId: string;
  snippet: string;
  similarity: number;
  citationRef: string;
};

export type SearchResult = {
  state: "READY" | "INDEXING" | "FAILED" | "NO_DOCUMENTS";
  hits: SearchHit[];
  readyDocuments: number;
  pendingDocuments: number;
  failedDocuments: number;
};

export const searchApi = {
  search: async (projectId: string, query: string) => {
    const token = await authApi.csrf();
    return apiRequest<SearchResult>(`/api/projects/${encodeURIComponent(projectId)}/search`, {
      method: "POST", body: JSON.stringify({ query }), headers: { "X-CSRF-TOKEN": token },
    });
  },
};

export function searchError(cause: unknown): string {
  if (!(cause instanceof ApiError) || cause.status === 0) return "Could not reach search. Try again.";
  if (cause.status === 401) return "Your session expired. Sign in again.";
  if (cause.status === 403) return "Your security token expired or access is denied. Refresh and try again.";
  if (cause.status === 404) return "This project is unavailable.";
  if (cause.status === 429) return "Too many searches. Wait a few minutes and try again.";
  if (cause.status === 400) return "Enter a search phrase of 3 to 500 characters.";
  return "Search is temporarily unavailable. Your documents remain available.";
}
