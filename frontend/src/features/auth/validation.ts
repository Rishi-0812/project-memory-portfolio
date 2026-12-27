export function validEmail(email: string) {
  return email.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);
}

export function passwordProblem(password: string): string | null {
  if (password.trim().length === 0) return "Enter a password.";
  if (password.length < 15) return "Use at least 15 characters.";
  if (password.length > 72 || new TextEncoder().encode(password).length > 72) {
    return "Use no more than 72 UTF-8 bytes.";
  }
  return null;
}

export function verificationTokenFromHash(hash: string): string | null {
  const token = new URLSearchParams(hash.replace(/^#/, "")).get("token");
  return token && /^[A-Za-z0-9_-]{43}$/.test(token) ? token : null;
}
