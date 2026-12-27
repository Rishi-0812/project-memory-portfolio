"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { AuthLayout } from "@/components/auth/auth-layout";
import { FormNotice } from "@/components/auth/form-fields";
import { Button } from "@/components/ui/button";
import { ApiError, authApi, safeAuthError } from "@/features/auth/api";
import { useAuth } from "@/features/auth/auth-context";

export default function DashboardPage() {
  const router = useRouter();
  const { state, clear, refresh } = useAuth();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const inFlight = useRef(false);

  useEffect(() => { if (state.status === "anonymous") router.replace("/login"); }, [state.status, router]);

  async function logout() {
    if (inFlight.current) return;
    inFlight.current = true; setPending(true); setError("");
    try {
      const token = await authApi.csrf();
      await authApi.logout(token);
      try {
        await authApi.me();
        setError("Sign out could not be confirmed. Please try again.");
      } catch (cause) {
        if (cause instanceof ApiError && cause.status === 401) { clear(); router.replace("/login"); }
        else { await refresh(); setError("Sign out could not be confirmed. Please try again."); }
      }
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 401) { clear(); router.replace("/login"); }
      else setError(safeAuthError(cause, "logout"));
    } finally { inFlight.current = false; setPending(false); }
  }

  if (state.status === "loading" || state.status === "anonymous") return <AuthLayout title="Checking your session" description="Please wait while we confirm your sign-in."><p role="status">Loading…</p></AuthLayout>;
  if (state.status === "error") return <AuthLayout title="Session unavailable" description="We could not confirm your sign-in."><div className="space-y-4"><FormNotice error>Check your connection and try again.</FormNotice><Button onClick={() => void refresh()}>Retry</Button><Link className="ml-4 text-sm text-primary hover:underline" href="/login">Sign in</Link></div></AuthLayout>;
  return <AuthLayout title="Welcome to Project Memory" description="Your account session is active. You can now create and join real projects.">
    <div className="space-y-5">
      <div className="rounded-lg border border-border bg-muted p-4"><p className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">Signed in as</p><p className="mt-1 break-all text-sm font-medium">{state.user.email}</p></div>
      <FormNotice>The Overview and Documents previews still contain fictional demo data. Real projects are available separately.</FormNotice>
      <Link href="/projects" className="block rounded-lg bg-primary px-4 py-3 text-center text-sm font-semibold text-white hover:bg-primary/80">Open my projects</Link>
      {error && <FormNotice error>{error}</FormNotice>}
      <Button onClick={() => void logout()} disabled={pending} className="h-10 w-full">{pending ? "Signing out…" : "Sign out"}</Button>
      <Link href="/" className="block text-center text-sm font-semibold text-primary hover:underline">Explore demo workspace</Link>
    </div>
  </AuthLayout>;
}
