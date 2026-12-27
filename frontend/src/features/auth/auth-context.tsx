"use client";

import { createContext, useContext, useEffect, useRef, useState } from "react";
import { ApiError, authApi, type AuthenticatedUser } from "./api";

type AuthState = { status: "loading" } | { status: "anonymous" } | { status: "authenticated"; user: AuthenticatedUser } | { status: "error" };
type AuthContextValue = { state: AuthState; refresh: () => Promise<boolean>; clear: () => void };
const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [state, setState] = useState<AuthState>({ status: "loading" });
  const revision = useRef(0);
  const initialRequest = useRef<Promise<AuthenticatedUser> | null>(null);

  async function refresh() {
    const requestRevision = ++revision.current;
    try {
      const user = await authApi.me();
      if (requestRevision === revision.current) setState({ status: "authenticated", user });
      return true;
    } catch (error) {
      if (requestRevision === revision.current) setState(error instanceof ApiError && error.status === 401 ? { status: "anonymous" } : { status: "error" });
      return false;
    }
  }

  useEffect(() => {
    let active = true;
    const requestRevision = ++revision.current;
    initialRequest.current ??= authApi.me();
    initialRequest.current.then(
      (user) => { if (active && requestRevision === revision.current) setState({ status: "authenticated", user }); },
      (error) => { if (active && requestRevision === revision.current) setState(error instanceof ApiError && error.status === 401 ? { status: "anonymous" } : { status: "error" }); },
    );
    return () => { active = false; };
  }, []);

  return <AuthContext.Provider value={{ state, refresh, clear: () => { revision.current++; setState({ status: "anonymous" }); } }}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) throw new Error("useAuth must be used inside AuthProvider");
  return context;
}
