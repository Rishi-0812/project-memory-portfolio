import Link from "next/link";
import { Sparkles } from "lucide-react";

export function AuthLayout({ title, description, children }: { title: string; description: string; children: React.ReactNode }) {
  return (
    <>
    <a href="#main-content" className="sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:not-sr-only focus:rounded-md focus:bg-white focus:px-4 focus:py-2 focus:text-sm focus:font-semibold focus:text-foreground focus:shadow-lg">Skip to main content</a>
    <main id="main-content" className="flex min-h-screen items-center justify-center px-4 py-10 sm:px-6">
      <div className="w-full max-w-md">
        <Link href="/" className="mb-8 flex items-center justify-center gap-2 text-lg font-bold text-foreground">
          <span className="flex size-9 items-center justify-center rounded-lg bg-primary text-white"><Sparkles className="size-5" aria-hidden="true" /></span>
          Project Memory
        </Link>
        <div className="rounded-2xl border border-border bg-card p-6 shadow-sm sm:p-8">
          <h1 className="text-2xl font-semibold tracking-tight text-foreground">{title}</h1>
          <p className="mt-2 text-sm leading-6 text-muted-foreground">{description}</p>
          <div className="mt-7">{children}</div>
        </div>
        <p className="mt-5 text-center text-xs text-muted-foreground">Your account is separate from the fictional demo workspace.</p>
      </div>
    </main>
    </>
  );
}
