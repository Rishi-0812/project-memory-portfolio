import { ApiError, apiRequest, apiResponse, authApi } from "@/features/auth/api";

export type ProjectDocument = {
  id: string;
  projectId: string;
  originalFilename: string;
  contentType: "application/pdf";
  sizeBytes: number;
  uploadedBy: string;
  createdAt: string;
  processingStatus: "PENDING" | "PROCESSING" | "READY" | "NO_TEXT" | "FAILED";
  processedAt: string | null;
  retryEligible: boolean;
};

const base = (projectId: string) => `/api/projects/${encodeURIComponent(projectId)}/documents`;

export const documentsApi = {
  list: (projectId: string) => apiRequest<ProjectDocument[]>(base(projectId)),
  read: (projectId: string, id: string) => apiRequest<ProjectDocument>(`${base(projectId)}/${encodeURIComponent(id)}`),
  upload: async (projectId: string, file: File) => {
    const token = await authApi.csrf();
    const body = new FormData();
    body.append("file", file);
    return apiRequest<ProjectDocument>(base(projectId), {
      method: "POST", body, headers: { "X-CSRF-TOKEN": token },
    });
  },
  download: async (projectId: string, id: string) => {
    const response = await apiResponse(`${base(projectId)}/${encodeURIComponent(id)}/download`);
    return response.blob();
  },
  delete: async (projectId: string, id: string) => {
    const token = await authApi.csrf();
    await apiResponse(`${base(projectId)}/${encodeURIComponent(id)}`, {
      method: "DELETE", headers: { "X-CSRF-TOKEN": token },
    });
  },
  retry: async (projectId: string, id: string) => {
    const token = await authApi.csrf();
    return apiRequest<ProjectDocument>(`${base(projectId)}/${encodeURIComponent(id)}/processing/retry`, {
      method: "POST", headers: { "X-CSRF-TOKEN": token },
    });
  },
};

export function documentError(cause: unknown): string {
  if (!(cause instanceof ApiError) || cause.status === 0) return "Could not reach the document service. Try again.";
  if (cause.status === 401) return "Your session expired. Sign in again.";
  if (cause.code === "reauth_required") return "Sign in again before deleting a document.";
  if (cause.status === 403) return "You do not have permission for this document action.";
  if (cause.status === 404) return "This document or project is unavailable.";
  if (cause.status === 400) return "Choose a PDF with a safe filename and try again.";
  if (cause.status === 413) return "The PDF is larger than the 20 MiB limit.";
  if (cause.status === 415) return "Only PDF files are supported.";
  if (cause.status === 422) return "This PDF is empty, invalid, or encrypted.";
  if (cause.code === "document_retry_cooldown") return "Wait five minutes after the last failure before retrying.";
  if (cause.code === "document_retry_limit_reached") return "The manual processing retry limit was reached.";
  if (cause.status === 429) return "Too many uploads. Try again later.";
  if (cause.status === 409) return "This document is not in a retryable processing state.";
  return "The document service is temporarily unavailable. Try again.";
}
