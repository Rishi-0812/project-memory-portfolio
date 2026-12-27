"use client";

import { useRef, useState, type FormEvent } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { AuthLayout } from "@/components/auth/auth-layout";
import { EmailField, FormNotice, PasswordField } from "@/components/auth/form-fields";
import { Button } from "@/components/ui/button";
import { authApi, safeAuthError } from "@/features/auth/api";
import { useAuth } from "@/features/auth/auth-context";
import { validEmail } from "@/features/auth/validation";

export default function LoginPage() {
  const router = useRouter();
  const { refresh } = useAuth();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [pending, setPending] = useState(false);
  const inFlight = useRef(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (inFlight.current) return;
    if (!validEmail(email.trim()) || !password) { setError("Enter a valid email address and password."); return; }
    setError(""); inFlight.current = true; setPending(true);
    try {
      const token = await authApi.csrf();
      await authApi.login(email.trim(), password, token);
      setPassword("");
      // Login rotates the session and clears the previous token. Bootstrap a fresh one.
      const confirmed = await refresh();
      if (confirmed) {
        // If this fetch fails, a later write will bootstrap again; the verified session remains valid.
        await authApi.csrf().catch(() => undefined);
        router.replace("/dashboard");
      }
      else setError("Sign in succeeded, but we could not confirm your session. Please try again.");
    } catch (cause) {
      setError(safeAuthError(cause, "login"));
    } finally { inFlight.current = false; setPending(false); }
  }

  return <AuthLayout title="Sign in" description="Use your verified Project Memory account.">
    <form onSubmit={submit} noValidate className="space-y-5">
      <EmailField value={email} onChange={setEmail} />
      <PasswordField value={password} onChange={setPassword} />
      {error && <FormNotice error>{error}</FormNotice>}
      <Button type="submit" className="h-11 w-full" disabled={pending}>{pending ? "Signing in…" : "Sign in"}</Button>
      <p className="text-center text-sm text-muted-foreground">Need an account? <Link href="/register" className="font-semibold text-primary hover:underline">Register</Link></p>
      <p className="text-center text-sm text-muted-foreground"><Link href="/verify-email" className="font-semibold text-primary hover:underline">Request a verification link</Link></p>
    </form>
  </AuthLayout>;
}
