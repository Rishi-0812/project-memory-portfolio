"use client";

import { AlertCircle } from "lucide-react";
import { Button } from "@/components/ui/button";

export default function Error({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <div className="flex min-h-96 flex-col items-center justify-center rounded-xl border border-border bg-white px-6 text-center" role="alert"><AlertCircle className="mb-4 size-9 text-destructive" aria-hidden="true" /><h1 className="text-xl font-semibold">This page could not load</h1><p className="mt-2 max-w-sm text-sm text-muted-foreground">Please try again. If the problem continues, restart the local development server.</p><Button onClick={reset} className="mt-5">Try again</Button></div>;
}
