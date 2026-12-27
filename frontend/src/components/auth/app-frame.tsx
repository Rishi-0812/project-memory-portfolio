"use client";

import { usePathname } from "next/navigation";
import { AppShell } from "@/components/app-shell/app-shell";

const identityPaths = new Set(["/register", "/verify-email", "/login", "/dashboard"]);

export function AppFrame({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  return identityPaths.has(pathname) || pathname.startsWith("/projects") ? children : <AppShell>{children}</AppShell>;
}
