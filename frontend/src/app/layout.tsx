import type { Metadata } from "next";
import "@fontsource-variable/inter";
import "./globals.css";
import { AppFrame } from "@/components/auth/app-frame";
import { Suspense } from "react";

export const metadata: Metadata = {
  title: "Project Memory",
  description: "An evidence-grounded project knowledge workspace",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="en">
      <body>
        <Suspense fallback={<main className="p-8" role="status">Loading workspace…</main>}>
          <AppFrame>{children}</AppFrame>
        </Suspense>
      </body>
    </html>
  );
}
