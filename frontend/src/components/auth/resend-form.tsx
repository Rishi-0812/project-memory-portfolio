"use client";

import { useRef, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { authApi, safeAuthError } from "@/features/auth/api";
import { validEmail } from "@/features/auth/validation";
import { EmailField, FormNotice } from "./form-fields";

export function ResendForm({ initialEmail = "" }: { initialEmail?: string }) {
  const [email, setEmail] = useState(initialEmail);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [pending, setPending] = useState(false);
  const inFlight = useRef(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (inFlight.current) return;
    setError(""); setNotice("");
    if (!validEmail(email.trim())) { setError("Enter a valid email address."); return; }
    inFlight.current = true; setPending(true);
    try {
      await authApi.resendVerification(email.trim());
      setNotice("If an eligible account exists, a new verification email has been requested. Check your inbox.");
    } catch (cause) { setError(safeAuthError(cause, "resend")); }
    finally { inFlight.current = false; setPending(false); }
  }

  return (
    <form onSubmit={submit} noValidate className="space-y-4">
      <EmailField value={email} onChange={setEmail} error={error === "Enter a valid email address." ? error : undefined} />
      {error && error !== "Enter a valid email address." && <FormNotice error>{error}</FormNotice>}
      {notice && <FormNotice>{notice}</FormNotice>}
      <Button type="submit" className="h-11 w-full" disabled={pending || !!notice}>{pending ? "Requesting…" : "Request verification email"}</Button>
    </form>
  );
}
