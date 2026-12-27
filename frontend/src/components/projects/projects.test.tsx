import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ProjectsHome } from "./projects-home";
import { ProjectDetail } from "./project-detail";

const push = vi.fn();
const replace = vi.fn();
const account = { id: "00000000-0000-0000-0000-000000000001", email: "owner@example.test", verified: true };
const project = { id: "00000000-0000-0000-0000-000000000010", name: "Atlas", description: "Real workspace", role: "OWNER", createdAt: "2026-01-01", updatedAt: "2026-01-01" };
const member = { userId: account.id, email: account.email, role: "OWNER", joinedAt: "2026-01-01" };
let authState: object = { status: "authenticated", user: account };

vi.mock("next/navigation", () => ({ useRouter: () => ({ push, replace }) }));
vi.mock("@/features/auth/auth-context", () => ({ useAuth: () => ({ state: authState, refresh: vi.fn() }) }));

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

beforeEach(() => { push.mockClear(); replace.mockClear(); authState = { status: "authenticated", user: account }; });
afterEach(() => vi.unstubAllGlobals());

describe("real projects", () => {
  it("shows an empty account and creates a project with a credentialed CSRF-protected request", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json([]))
      .mockResolvedValueOnce(json({ token: "csrf-1" }))
      .mockResolvedValueOnce(json(project, 201));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<ProjectsHome />);
    expect(await screen.findByText("No projects yet")).toBeInTheDocument();
    await user.type(screen.getByLabelText("Project name"), "Atlas");
    await user.type(screen.getByLabelText("Description"), "Real workspace");
    await user.click(screen.getByRole("button", { name: "Create project" }));
    expect(await screen.findByText("Created Atlas.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Atlas/ })).toHaveAttribute("href", `/projects/${project.id}`);
    expect(fetchMock).toHaveBeenNthCalledWith(3, "http://localhost:8080/api/projects", expect.objectContaining({
      method: "POST", credentials: "include", body: JSON.stringify({ name: "Atlas", description: "Real workspace" }),
      headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-1" }),
    }));
  });

  it("selects a real project and handles a project-list error with retry", async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ code: "project_unavailable" }, 503))
      .mockResolvedValueOnce(json([project]));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<ProjectsHome />);
    expect(await screen.findByRole("alert")).toHaveTextContent("temporarily unavailable");
    await user.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("link", { name: /Atlas/ })).toBeInTheDocument();
    await user.selectOptions(screen.getAllByLabelText("Current project")[0], project.id);
    expect(push).toHaveBeenCalledWith(`/projects/${project.id}`);
  });

  it("lets an owner add a verified member and change the member role", async () => {
    const added = { userId: "00000000-0000-0000-0000-000000000002", email: "teammate@example.test", role: "MEMBER", joinedAt: "2026-01-02" };
    const fetchMock = vi.fn().mockResolvedValueOnce(json([project]))
      .mockResolvedValueOnce(json(project)).mockResolvedValueOnce(json([member]))
      .mockResolvedValueOnce(json({ token: "csrf-add" })).mockResolvedValueOnce(json(added, 201))
      .mockResolvedValueOnce(json({ token: "csrf-role" })).mockResolvedValueOnce(json({ ...added, role: "VIEWER" }));
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup(); render(<ProjectDetail projectId={project.id} />);
    expect(await screen.findByRole("heading", { name: "Members" })).toBeInTheDocument();
    await user.type(screen.getByLabelText("Account email"), added.email);
    await user.click(screen.getByRole("button", { name: "Add member" }));
    expect(await screen.findByText("Member added.")).toBeInTheDocument();
    const row = screen.getByText(added.email).closest("li")!;
    await user.selectOptions(within(row).getByLabelText(`Role for ${added.email}`), "VIEWER");
    expect(await screen.findByText("Member role updated.")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenNthCalledWith(5, `http://localhost:8080/api/projects/${project.id}/members`, expect.objectContaining({
      method: "POST", credentials: "include", headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-add" }),
    }));
    expect(fetchMock).toHaveBeenNthCalledWith(7, `http://localhost:8080/api/projects/${project.id}/members/${added.userId}`, expect.objectContaining({
      method: "PATCH", body: JSON.stringify({ role: "VIEWER" }), headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-role" }),
    }));
  });

  it("hides management controls from a viewer and handles unauthorized project reads", async () => {
    const viewerProject = { ...project, role: "VIEWER" };
    const fetchMock = vi.fn().mockResolvedValueOnce(json([viewerProject]))
      .mockResolvedValueOnce(json(viewerProject)).mockResolvedValueOnce(json([member]));
    vi.stubGlobal("fetch", fetchMock);
    const { unmount } = render(<ProjectDetail projectId={project.id} />);
    expect(await screen.findByRole("heading", { name: "Members" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add member" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Save details" })).not.toBeInTheDocument();
    unmount();
    vi.stubGlobal("fetch", vi.fn().mockResolvedValueOnce(json([], 401)));
    render(<ProjectsHome />);
    expect(await screen.findByRole("alert")).toHaveTextContent("session expired");
  });

  it("does not request project data before authentication is confirmed", async () => {
    authState = { status: "anonymous" };
    const fetchMock = vi.fn(); vi.stubGlobal("fetch", fetchMock);
    render(<ProjectsHome />);
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/login"));
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
