import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ProjectAsk } from "./project-ask";

const project = { id: "00000000-0000-0000-0000-000000000010", name: "Atlas", role: "VIEWER",
  description: "Fictional test project", createdAt: "2026-01-01", updatedAt: "2026-01-01" };
let authState: object = { status: "authenticated", user: { id: "user-1", verified: true } };
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }) }));
vi.mock("@/features/auth/auth-context", () => ({ useAuth: () => ({ state: authState, refresh: vi.fn() }) }));
function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}
afterEach(() => { vi.unstubAllGlobals(); authState = { status: "authenticated", user: { id: "user-1", verified: true } }; });

describe("real project Ask", () => {
  it("sends a session and CSRF-protected question and displays server citations", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json([project])).mockResolvedValueOnce(json(project))
      .mockResolvedValueOnce(json({ token: "csrf-test" }))
      .mockResolvedValueOnce(json({ state: "ANSWERED", message: "Check sources", indexing: false,
        segments: [{ text: "The fictional launch is in June.", citations: [{ documentId: "doc-1",
          filename: "fictional-plan.pdf", pageNumber: 2, chunkId: "chunk-1", citationRef: "ref-1",
          quote: "The schedule states June." }] }] }));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<ProjectAsk projectId={project.id} />);
    await screen.findByRole("heading", { name: "Ask Atlas" });
    await user.type(screen.getByLabelText("Your question"), "When is the launch?");
    await user.click(screen.getByRole("button", { name: "Ask Project" }));
    expect(await screen.findByText("The fictional launch is in June.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "fictional-plan.pdf, page 2" }))
      .toHaveAttribute("href", `/projects/${project.id}/documents/doc-1?page=2`);
    expect(fetchMock).toHaveBeenNthCalledWith(4, `http://localhost:8080/api/projects/${project.id}/ask`,
      expect.objectContaining({ method: "POST", credentials: "include",
        body: JSON.stringify({ question: "When is the launch?" }),
        headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-test" }) }));
  });

  it("shows abstention and then a sanitized failure", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json([project])).mockResolvedValueOnce(json(project))
      .mockResolvedValueOnce(json({ token: "one" }))
      .mockResolvedValueOnce(json({ state: "INSUFFICIENT_EVIDENCE", message: "No reliable evidence.",
        indexing: true, segments: [] }))
      .mockResolvedValueOnce(json({ token: "two" }))
      .mockResolvedValueOnce(json({ code: "generation_unavailable" }, 503));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<ProjectAsk projectId={project.id} />);
    await screen.findByRole("heading", { name: "Ask Atlas" });
    await user.type(screen.getByLabelText("Your question"), "What is the plan?");
    await user.click(screen.getByRole("button", { name: "Ask Project" }));
    expect(await screen.findByText("No reliable evidence.")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Ask Project" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("temporarily unavailable");
    expect(screen.queryByText("No reliable evidence.")).not.toBeInTheDocument();
  });

  it("does not request private data before authentication", () => {
    authState = { status: "anonymous" };
    const fetchMock = vi.fn(); vi.stubGlobal("fetch", fetchMock);
    render(<ProjectAsk projectId={project.id} />);
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
