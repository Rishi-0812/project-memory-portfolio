import { AuthProvider } from "@/features/auth/auth-context";

export default function IdentityLayout({ children }: { children: React.ReactNode }) {
  return <AuthProvider>{children}</AuthProvider>;
}
