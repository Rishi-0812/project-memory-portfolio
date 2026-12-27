"use client";

import { useRef, useState, type FormEvent } from "react";
import Link from "next/link";
import { AuthLayout } from "@/components/auth/auth-layout";
import { EmailField, FormNotice, PasswordField } from "@/components/auth/form-fields";
import { ResendForm } from "@/components/auth/resend-form";
import { Button } from "@/components/ui/button";
import { authApi, safeAuthError } from "@/features/auth/api";
import { passwordProblem, validEmail } from "@/features/auth/validation";

export default function RegisterPage() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [pending, setPending] = useState(false);
  const [accepted, setAccepted] = useState(false);
  const inFlight = useRef(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (inFlight.current) return;
    const nextErrors: Record<string, string> = {};
    if (!validEmail(email.trim())) nextErrors.email = "Enter a valid email address.";
    const problem = passwordProblem(password);
    if (problem) nextErrors.password = problem;
    if (confirmation !== password) nextErrors.confirmation = "Passwords do not match.";
    setErrors(nextErrors);
    if (Object.keys(nextErrors).length) return;
    inFlight.current = true; setPending(true);
    try { await authApi.register(email.trim(), password); setAccepted(true); setPassword(""); setConfirmation(""); }
    catch (cause) { setErrors({ form: safeAuthError(cause, "register") }); }
    finally { inFlight.current = false; setPending(false); }
  }

  return <AuthLayout title="Create your account" description="Register with your email address. Verification is required before you can sign in.">
    {accepted ? <div className="space-y-6">
      <FormNotice>If an eligible account was registered, check its inbox for a verification link.</FormNotice>
      <Link href="/login" className="inline-block text-sm font-semibold text-primary underline-offset-4 hover:underline">Go to sign in</Link>
      <div className="border-t border-border pt-6"><h2 className="mb-3 text-base font-semibold">Need another verification email?</h2><ResendForm initialEmail={email.trim()} /></div>
    </div> : <form onSubmit={submit} noValidate className="space-y-5">
      <EmailField value={email} onChange={setEmail} error={errors.email} />
      <PasswordField value={password} onChange={setPassword} error={errors.password} autoComplete="new-password" description="At least 15 characters and no more than 72 UTF-8 bytes." />
      <PasswordField id="confirmation" label="Confirm password" value={confirmation} onChange={setConfirmation} error={errors.confirmation} autoComplete="new-password" />
      {errors.form && <FormNotice error>{errors.form}</FormNotice>}
      <Button type="submit" className="h-11 w-full" disabled={pending}>{pending ? "Creating account…" : "Create account"}</Button>
      <p className="text-center text-sm text-muted-foreground">Already registered? <Link href="/login" className="font-semibold text-primary hover:underline">Sign in</Link></p>
    </form>}
  </AuthLayout>;
}
