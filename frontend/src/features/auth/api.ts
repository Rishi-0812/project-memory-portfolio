export type AuthenticatedUser = { id: string; email: string; verified: true };

// Local development uses the separate API port. Production defaults to the same HTTPS origin.
const configuredUrl = process.env.NEXT_PUBLIC_API_BASE_URL ?? (process.env.NODE_ENV === "production" ? "" : "http://localhost:8080");
const apiBaseUrl = configuredUrl.replace(/\/$/, "");

export class ApiError extends Error {
  constructor(public readonly status: number, public readonly code?: string) {
    super(`Request failed with status ${status}`);
  }
}

export async function apiResponse(path: string, init: RequestInit = {}): Promise<Response> {
  let response: Response;
  try {
    response = await fetch(`${apiBaseUrl}${path}`, {
      ...init,
      credentials: "include",
      cache: "no-store",
      headers: { ...(init.body && !(init.body instanceof FormData) ? { "Content-Type": "application/json" } : {}), ...init.headers },
    });
  } catch {
    throw new ApiError(0);
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null) as { code?: string } | null;
    throw new ApiError(response.status, body?.code);
  }
  return response;
}

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await apiResponse(path, init);
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

export const authApi = {
  register: (email: string, password: string) =>
    apiRequest<{ status: "registration_received" }>("/api/auth/register", {
      method: "POST", body: JSON.stringify({ email, password }),
    }),
  verifyEmail: (token: string) =>
    apiRequest<void>("/api/auth/verify-email", { method: "POST", body: JSON.stringify({ token }) }),
  resendVerification: (email: string) =>
    apiRequest<{ status: "verification_requested" }>("/api/auth/resend-verification", {
      method: "POST", body: JSON.stringify({ email }),
    }),
  csrf: async () => (await apiRequest<{ token: string }>("/api/auth/csrf")).token,
  login: (email: string, password: string, csrfToken: string) =>
    apiRequest<AuthenticatedUser>("/api/auth/login", {
      method: "POST", body: JSON.stringify({ email, password }),
      headers: { "X-CSRF-TOKEN": csrfToken },
    }),
  me: () => apiRequest<AuthenticatedUser>("/api/auth/me"),
  logout: (csrfToken: string) =>
    apiRequest<void>("/api/auth/logout", { method: "POST", headers: { "X-CSRF-TOKEN": csrfToken } }),
};

export function safeAuthError(error: unknown, context: "register" | "verify" | "resend" | "login" | "logout") {
  const status = error instanceof ApiError ? error.status : 0;
  if (status === 429) return "Too many requests. Please wait before trying again.";
  if (status === 503) return "This service is temporarily unavailable. Please try again later.";
  if (status === 0) return "Could not reach the server. Check your connection and try again.";
  if (status === 403) return "Your security token expired. Please try again.";
  if (context === "login" && status === 400) return "Enter a valid email address and password.";
  if (context === "login" && status === 401) return "Invalid email or password. Check your details or verify your email.";
  if (context === "verify" && status === 400) return "This verification link is invalid or expired. Request a new one below.";
  if (context === "register" && status === 400) return "Check your email and password, then try again.";
  if (context === "logout") return "Could not sign out. Please try again.";
  return "Something went wrong. Please try again.";
}
