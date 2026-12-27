import { StrictMode } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import RegisterPage from "@/app/(identity)/register/page";
import VerifyEmailPage from "@/app/(identity)/verify-email/page";
import LoginPage from "@/app/(identity)/login/page";
import DashboardPage from "@/app/(identity)/dashboard/page";
import { AuthProvider } from "./auth-context";

const replace = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace }), usePathname: () => "/login" }));

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}
function response(status = 204) { return new Response(null, { status }); }

beforeEach(() => { replace.mockClear(); window.history.replaceState({}, "", "/"); });
afterEach(() => vi.unstubAllGlobals());

describe("registration and verification", () => {
  it("validates the form before sending a registration request", async () => {
    const fetchMock = vi.fn(); vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<RegisterPage />);
    expect(screen.getByRole("link", { name: "Skip to main content" })).toHaveAttribute("href", "#main-content");
    await user.click(screen.getByRole("button", { name: "Create account" }));
    expect(screen.getByText("Enter a valid email address.")).toBeInTheDocument();
    expect(screen.getByText("Enter a password.")).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("sends registration data and shows the generic accepted message", async () => {
    const fetchMock = vi.fn().mockResolvedValue(json({ status: "registration_received" }, 202)); vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<RegisterPage />);
    await user.type(screen.getByLabelText("Email address"), "person@example.test");
    await user.type(screen.getByLabelText("Password", { exact: true }), "a-long-dummy-password");
    await user.type(screen.getByLabelText("Confirm password"), "a-long-dummy-password");
    await user.click(screen.getByRole("button", { name: "Create account" }));
    expect(await screen.findByText(/If an eligible account was registered/)).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith("http://localhost:8080/api/auth/register", expect.objectContaining({ credentials: "include", body: JSON.stringify({ email: "person@example.test", password: "a-long-dummy-password" }) }));
  });

  it("removes the fragment before one verification POST even in Strict Mode", async () => {
    const token = "A".repeat(43); window.history.replaceState({}, "", `/verify-email#token=${token}`);
    const fetchMock = vi.fn().mockResolvedValue(response()); vi.stubGlobal("fetch", fetchMock);
    render(<StrictMode><VerifyEmailPage /></StrictMode>);
    expect(window.location.hash).toBe("");
    expect(await screen.findByText("Your email is verified. You can now sign in.")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledWith("http://localhost:8080/api/auth/verify-email", expect.objectContaining({ body: JSON.stringify({ token }) }));
  });

  it("offers resend after an invalid token without exposing account existence", async () => {
    window.history.replaceState({}, "", `/verify-email#token=${"A".repeat(43)}`);
    const fetchMock = vi.fn().mockResolvedValueOnce(json({}, 400)).mockResolvedValueOnce(json({ status: "verification_requested" }, 202));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<VerifyEmailPage />);
    expect(await screen.findByText(/verification link is invalid or expired/)).toBeInTheDocument();
    await user.type(screen.getByLabelText("Email address"), "person@example.test");
    await user.click(screen.getByRole("button", { name: "Request verification email" }));
    expect(await screen.findByText(/If an eligible account exists/)).toBeInTheDocument();
  });

  it("shows a safe resend rate-limit message", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(response(429)));
    const user = userEvent.setup(); render(<VerifyEmailPage />);
    await screen.findByText(/verification link is missing or invalid/);
    await user.type(screen.getByLabelText("Email address"), "person@example.test");
    await user.click(screen.getByRole("button", { name: "Request verification email" }));
    expect(await screen.findByText(/Too many requests/)).toBeInTheDocument();
  });
});

describe("login and session", () => {
  it("loads /me once when Strict Mode replays the provider effect", async () => {
    const fetchMock = vi.fn().mockResolvedValue(response(401)); vi.stubGlobal("fetch", fetchMock);
    render(<StrictMode><AuthProvider><LoginPage /></AuthProvider></StrictMode>);
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
  });

  it("bootstraps CSRF, logs in with its header, restores /me and navigates", async () => {
    const account = { id: "id", email: "person@example.test", verified: true };
    const fetchMock = vi.fn().mockResolvedValueOnce(response(401)) // AuthProvider startup
      .mockResolvedValueOnce(json({ token: "csrf-before" }))
      .mockResolvedValueOnce(json(account))
      .mockResolvedValueOnce(json(account)) // /me after login
      .mockResolvedValueOnce(json({ token: "csrf-after" }));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<AuthProvider><LoginPage /></AuthProvider>);
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
    await user.type(screen.getByLabelText("Email address"), "person@example.test");
    await user.type(screen.getByLabelText("Password"), "dummy-password-12345");
    await user.click(screen.getByRole("button", { name: "Sign in" }));
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/dashboard"));
    expect(fetchMock).toHaveBeenNthCalledWith(3, "http://localhost:8080/api/auth/login", expect.objectContaining({ headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-before" }), credentials: "include" }));
    expect(fetchMock).toHaveBeenNthCalledWith(5, "http://localhost:8080/api/auth/csrf", expect.anything());
  });

  it("shows generic invalid-credential and rate-limit errors", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(response(401))
      .mockResolvedValueOnce(json({ token: "one" })).mockResolvedValueOnce(response(401))
      .mockResolvedValueOnce(json({ token: "two" })).mockResolvedValueOnce(response(429));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<AuthProvider><LoginPage /></AuthProvider>);
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
    await user.type(screen.getByLabelText("Email address"), "person@example.test");
    await user.type(screen.getByLabelText("Password"), "wrong-password");
    await user.click(screen.getByRole("button", { name: "Sign in" }));
    expect(await screen.findByText(/Invalid email or password/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Sign in" }));
    expect(await screen.findByText(/Too many requests/)).toBeInTheDocument();
    expect(replace).not.toHaveBeenCalled();
  });

  it("restores a session before showing user data, then logs out with CSRF", async () => {
    const account = { id: "id", email: "person@example.test", verified: true };
    let restore!: (value: Response) => void;
    const first = new Promise<Response>((resolve) => { restore = resolve; });
    const fetchMock = vi.fn().mockReturnValueOnce(first)
      .mockResolvedValueOnce(json({ token: "csrf-logout" }))
      .mockResolvedValueOnce(response())
      .mockResolvedValueOnce(response(401));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<AuthProvider><DashboardPage /></AuthProvider>);
    expect(screen.queryByText("person@example.test")).not.toBeInTheDocument();
    restore(json(account));
    expect(await screen.findByText("person@example.test")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Sign out" }));
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/login"));
    expect(fetchMock).toHaveBeenNthCalledWith(3, "http://localhost:8080/api/auth/logout", expect.objectContaining({ headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-logout" }) }));
    expect(fetchMock).toHaveBeenNthCalledWith(4, "http://localhost:8080/api/auth/me", expect.anything());
    expect(screen.queryByText("person@example.test")).not.toBeInTheDocument();
  });

  it("redirects an expired session and keeps private content hidden", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(response(401)));
    render(<AuthProvider><DashboardPage /></AuthProvider>);
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/login"));
    expect(screen.queryByText("Signed in as")).not.toBeInTheDocument();
  });

  it("shows a retry state when /me cannot reach the backend", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new Error("offline")));
    render(<AuthProvider><DashboardPage /></AuthProvider>);
    expect(await screen.findByText("Session unavailable")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Retry" })).toBeInTheDocument();
    expect(replace).not.toHaveBeenCalled();
  });

  it("keeps the account visible when logout fails", async () => {
    const account = { id: "id", email: "person@example.test", verified: true };
    const fetchMock = vi.fn().mockResolvedValueOnce(json(account))
      .mockResolvedValueOnce(json({ token: "csrf" }))
      .mockResolvedValueOnce(response(503));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<AuthProvider><DashboardPage /></AuthProvider>);
    await screen.findByText("person@example.test");
    await user.click(screen.getByRole("button", { name: "Sign out" }));
    expect(await screen.findByText(/temporarily unavailable/)).toBeInTheDocument();
    expect(screen.getByText("person@example.test")).toBeInTheDocument();
    expect(replace).not.toHaveBeenCalled();
  });
});
