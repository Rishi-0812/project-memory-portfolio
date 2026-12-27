"use client";

import { useState } from "react";
import { Eye, EyeOff } from "lucide-react";

const fieldClass = "mt-2 block h-11 w-full rounded-lg border border-input bg-white px-3 text-sm text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring aria-invalid:border-destructive";

export function EmailField({ value, onChange, error }: { value: string; onChange: (value: string) => void; error?: string }) {
  return (
    <div>
      <label htmlFor="email" className="text-sm font-medium">Email address</label>
      <input id="email" name="email" type="email" autoComplete="email" value={value} onChange={(event) => onChange(event.target.value)} aria-invalid={!!error} aria-describedby={error ? "email-error" : undefined} className={fieldClass} required />
      {error && <p id="email-error" className="mt-1 text-sm text-destructive">{error}</p>}
    </div>
  );
}

export function PasswordField({ id = "password", label = "Password", value, onChange, error, autoComplete = "current-password", description }: {
  id?: string; label?: string; value: string; onChange: (value: string) => void; error?: string; autoComplete?: string; description?: string;
}) {
  const [visible, setVisible] = useState(false);
  return (
    <div>
      <label htmlFor={id} className="text-sm font-medium">{label}</label>
      <div className="relative">
        <input id={id} name={id} type={visible ? "text" : "password"} autoComplete={autoComplete} value={value} onChange={(event) => onChange(event.target.value)} aria-invalid={!!error} aria-describedby={[description && `${id}-help`, error && `${id}-error`].filter(Boolean).join(" ") || undefined} className={`${fieldClass} pr-12`} required />
        <button type="button" onClick={() => setVisible(!visible)} aria-label={`${visible ? "Hide" : "Show"} ${label.toLowerCase()}`} className="absolute inset-y-0 right-1 mt-2 flex w-10 items-center justify-center rounded-md text-muted-foreground hover:text-foreground">
          {visible ? <EyeOff className="size-4" aria-hidden="true" /> : <Eye className="size-4" aria-hidden="true" />}
        </button>
      </div>
      {description && <p id={`${id}-help`} className="mt-1 text-xs text-muted-foreground">{description}</p>}
      {error && <p id={`${id}-error`} className="mt-1 text-sm text-destructive">{error}</p>}
    </div>
  );
}

export function FormNotice({ children, error = false }: { children: React.ReactNode; error?: boolean }) {
  return <p role={error ? "alert" : "status"} className={`rounded-lg px-3 py-2 text-sm ${error ? "bg-red-50 text-destructive" : "bg-secondary text-secondary-foreground"}`}>{children}</p>;
}
