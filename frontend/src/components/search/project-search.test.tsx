import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ProjectSearch } from "./project-search";

const replace = vi.fn();
let authState: object = { status: "authenticated", user: { id: "user-1", verified: true } };
const project = { id: "00000000-0000-0000-0000-000000000010", name: "Atlas", role: "VIEWER",
  description: "Fictional test project", createdAt: "2026-01-01", updatedAt: "2026-01-01" };
const hit = { documentId: "00000000-0000-0000-0000-000000000020", filename: "fictional-plan.pdf",
  pageNumber: 2, chunkId: "00000000-0000-0000-0000-000000000030", snippet: "A source passage about the release plan.",
  similarity: 0.91, citationRef: "fictional-reference" };

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, push: vi.fn() }) }));
vi.mock("@/features/auth/auth-context", () => ({ useAuth: () => ({ state: authState, refresh: vi.fn() }) }));

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

beforeEach(() => { replace.mockClear(); authState = { status: "authenticated", user: { id: "user-1", verified: true } }; });
afterEach(() => vi.unstubAllGlobals());

describe("real project evidence search", () => {
  it("sends a credentialed CSRF-protected search and links cited source passages", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json([project])).mockResolvedValueOnce(json(project))
      .mockResolvedValueOnce(json({ token: "csrf-test" }))
      .mockResolvedValueOnce(json({ state: "READY", hits: [hit], readyDocuments: 1,
        pendingDocuments: 0, failedDocuments: 0 }));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<ProjectSearch projectId={project.id} />);
    await screen.findByRole("heading", { name: "Search Atlas" });
    await user.type(screen.getByLabelText("Search question or phrase"), "release plan");
    await user.click(screen.getByRole("button", { name: "Search evidence" }));
    expect(await screen.findByText(hit.snippet)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "fictional-plan.pdf, page 2" }))
      .toHaveAttribute("href", `/projects/${project.id}/documents/${hit.documentId}`);
    expect(fetchMock).toHaveBeenNthCalledWith(4,
      `http://localhost:8080/api/projects/${project.id}/search`, expect.objectContaining({
        method: "POST", credentials: "include", body: JSON.stringify({ query: "release plan" }),
        headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-test" }),
      }));
  });

  it("distinguishes indexing and no matches from service failure", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json([project])).mockResolvedValueOnce(json(project))
      .mockResolvedValueOnce(json({ token: "one" }))
      .mockResolvedValueOnce(json({ state: "INDEXING", hits: [], readyDocuments: 0,
        pendingDocuments: 1, failedDocuments: 0 }))
      .mockResolvedValueOnce(json({ token: "two" }))
      .mockResolvedValueOnce(json({ state: "READY", hits: [], readyDocuments: 1,
        pendingDocuments: 0, failedDocuments: 0 }))
      .mockResolvedValueOnce(json({ token: "three" }))
      .mockResolvedValueOnce(json({ code: "search_unavailable" }, 503));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<ProjectSearch projectId={project.id} />);
    await screen.findByRole("heading", { name: "Search Atlas" });
    await user.type(screen.getByLabelText("Search question or phrase"), "release plan");
    await user.click(screen.getByRole("button", { name: "Search evidence" }));
    expect(await screen.findByText(/still being indexed/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Search evidence" }));
    expect(await screen.findByText(/No matching passages/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Search evidence" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("temporarily unavailable");
  });

  it("does not fetch project data for an anonymous visitor", () => {
    authState = { status: "anonymous" };
    const fetchMock = vi.fn(); vi.stubGlobal("fetch", fetchMock);
    render(<ProjectSearch projectId={project.id} />);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(replace).not.toHaveBeenCalledWith(`/projects/${project.id}/search`);
  });

  it("clears the previous project's evidence when navigating to another project", async () => {
    const other = { ...project, id: "00000000-0000-0000-0000-000000000011", name: "Beacon" };
    const fetchMock = vi.fn().mockResolvedValueOnce(json([project])).mockResolvedValueOnce(json(project))
      .mockResolvedValueOnce(json({ token: "csrf-test" }))
      .mockResolvedValueOnce(json({ state: "READY", hits: [hit], readyDocuments: 1,
        pendingDocuments: 0, failedDocuments: 0 }))
      .mockResolvedValueOnce(json([other])).mockResolvedValueOnce(json(other));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();
    const view = render(<ProjectSearch projectId={project.id} />);
    await screen.findByRole("heading", { name: "Search Atlas" });
    await user.type(screen.getByLabelText("Search question or phrase"), "release plan");
    await user.click(screen.getByRole("button", { name: "Search evidence" }));
    expect(await screen.findByText(hit.snippet)).toBeInTheDocument();

    view.rerender(<ProjectSearch projectId={other.id} />);
    await screen.findByRole("heading", { name: "Search Beacon" });
    expect(screen.queryByText(hit.snippet)).not.toBeInTheDocument();
    expect(screen.getByLabelText("Search question or phrase")).toHaveValue("");
  });
});
