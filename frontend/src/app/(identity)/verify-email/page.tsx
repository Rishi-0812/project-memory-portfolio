"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { AuthLayout } from "@/components/auth/auth-layout";
import { FormNotice } from "@/components/auth/form-fields";
import { ResendForm } from "@/components/auth/resend-form";
import { ApiError, authApi, safeAuthError } from "@/features/auth/api";
import { verificationTokenFromHash } from "@/features/auth/validation";

type VerificationState = "checking" | "success" | "invalid" | "error";

export default function VerifyEmailPage() {
  const [state, setState] = useState<VerificationState>("checking");
  const [message, setMessage] = useState("");
  const started = useRef(false);

  useEffect(() => {
    if (started.current) return;
    started.current = true;
    const token = verificationTokenFromHash(window.location.hash);
    window.history.replaceState(window.history.state, "", window.location.pathname + window.location.search);
    if (!token) { queueMicrotask(() => setState("invalid")); return; }
    authApi.verifyEmail(token).then(
      () => setState("success"),
      (error) => {
        setMessage(safeAuthError(error, "verify"));
        setState(error instanceof ApiError && error.status === 400 ? "invalid" : "error");
      },
    );
  }, []);

  return <AuthLayout title="Verify your email" description="A valid link confirms your address. You will sign in separately afterward.">
    <div className="space-y-6">
      {state === "checking" && <FormNotice>Checking your verification link…</FormNotice>}
      {state === "success" && <><FormNotice>Your email is verified. You can now sign in.</FormNotice><Link href="/login" className="inline-block text-sm font-semibold text-primary hover:underline">Go to sign in</Link></>}
      {state === "invalid" && <><FormNotice error>{message || "This verification link is missing or invalid."}</FormNotice><h2 className="text-base font-semibold">Request a new link</h2><ResendForm /></>}
      {state === "error" && <><FormNotice error>{message}</FormNotice><h2 className="text-base font-semibold">Request a new link</h2><ResendForm /></>}
    </div>
  </AuthLayout>;
}
