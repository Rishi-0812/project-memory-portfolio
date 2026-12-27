import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ProjectDecisions } from "./project-decisions";
import type { DecisionSuggestion } from "@/features/decisions/api";

const projectId = "00000000-0000-0000-0000-000000000010";
const documentId = "00000000-0000-0000-0000-000000000020";
const suggestionId = "00000000-0000-0000-0000-000000000030";
const project = { id: projectId, name: "Atlas", description: "Fictional test project",
  role: "OWNER", createdAt: "2026-01-01", updatedAt: "2026-01-01" };
const documentItem = { id: documentId, projectId, originalFilename: "fictional-plan.pdf",
  contentType: "application/pdf", sizeBytes: 1024, uploadedBy: "fictional-user",
  createdAt: "2026-01-01", processingStatus: "READY", processedAt: "2026-01-02", retryEligible: false };
const evidence = { documentId, chunkId: "chunk-1", pageNumber: 2,
  quote: "The team decided to exclude payments from the MVP.", sourceState: "AVAILABLE" as const };
const suggestion: DecisionSuggestion = { id: suggestionId, documentId, title: "Exclude payments",
  statement: "Exclude payments from the fictional MVP.", classification: "DECISION",
  status: "PENDING", version: 0, createdAt: "2026-01-02", evidence: [evidence] };

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));
vi.mock("@/features/auth/auth-context", () => ({ useAuth: () => ({ state: {
  status: "authenticated", user: { id: "fictional-user", email: "fictional@example.test" },
}, refresh: vi.fn() }) }));

function json(value: unknown, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: { "Content-Type": "application/json" } });
}

function stubApi(role = "OWNER", proposed: DecisionSuggestion[] = [suggestion], confirmed: object[] = []) {
  let currentProposed = proposed;
  const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
    if (url.endsWith("/api/auth/csrf")) return json({ token: "csrf-test" });
    if (url.endsWith(`/decision-suggestions/${suggestionId}/approve`) && init?.method === "POST") {
      currentProposed = []; return json({ id: "new-decision" }, 201);
    }
    if (url.endsWith(`/decision-suggestions/${suggestionId}/reject`) && init?.method === "POST") {
      currentProposed = []; return new Response(null, { status: 204 });
    }
    if (url.endsWith(`/documents/${documentId}/decision-scan`) && init?.method === "POST") return json({ id: "scan-1", status: "PENDING" }, 202);
    if (url.endsWith(`/api/projects/${projectId}/decisions`) && init?.method === "POST") return json({ id: "manual-1" }, 201);
    if (url.endsWith("/supersede") && init?.method === "POST") return json({ id: "replacement-1" }, 201);
    if (url.endsWith(`/api/projects/${projectId}/decision-scans`)) return json([]);
    if (url.endsWith(`/api/projects/${projectId}/decision-suggestions`)) return json(currentProposed);
    if (url.endsWith(`/api/projects/${projectId}/decisions`)) return json(confirmed);
    if (url.endsWith(`/api/projects/${projectId}/documents`)) return json([documentItem]);
    if (url.endsWith(`/api/projects/${projectId}`)) return json({ ...project, role });
    if (url.endsWith("/api/projects")) return json([{ ...project, role }]);
    throw new Error(`Unexpected request: ${url}`);
  });
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

afterEach(() => vi.unstubAllGlobals());

describe("real project decisions", () => {
  it("shows evidence and history to viewers without review controls", async () => {
    stubApi("VIEWER", [suggestion], [{ id: "decision-1", title: "Use indigo",
      statement: "Use indigo for the fictional UI.", origin: "MANUAL", status: "ACTIVE",
      supersedesId: null, createdAt: "2026-01-03", evidence: [] }]);
    render(<ProjectDecisions projectId={projectId} />);
    expect(await screen.findByText(suggestion.statement)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Document page 2" })).toHaveAttribute("href",
      `/projects/${projectId}/documents/${documentId}?page=2`);
    expect(screen.getByText(/No linked evidence/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Review and approve" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Scan document" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Supersede" })).not.toBeInTheDocument();
  });

  it("queues a scan and approves an edited suggestion with CSRF and version", async () => {
    const requests = stubApi();
    const user = userEvent.setup();
    render(<ProjectDecisions projectId={projectId} />);
    await screen.findByText(suggestion.statement);
    await user.selectOptions(screen.getByLabelText("Source PDF"), documentId);
    await user.click(screen.getByRole("button", { name: "Scan document" }));
    expect(await screen.findByText(/Scan queued/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Review and approve" }));
    const form = screen.getByRole("heading", { name: "Review suggestion" }).parentElement!;
    await user.clear(within(form).getByLabelText("Decision statement"));
    await user.type(within(form).getByLabelText("Decision statement"), "Exclude payments until the fictional launch.");
    await user.click(within(form).getByRole("button", { name: "Confirm decision" }));
    expect(await screen.findByText(/Suggestion approved/)).toBeInTheDocument();
    expect(requests).toHaveBeenCalledWith(expect.stringContaining(`/decision-suggestions/${suggestionId}/approve`),
      expect.objectContaining({ method: "POST", credentials: "include",
        headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-test" }),
        body: JSON.stringify({ version: 0, title: "Exclude payments",
          statement: "Exclude payments until the fictional launch.", supersedesId: null }) }));
  });

  it("shows an unavailable source and a sanitized review failure", async () => {
    const requests = stubApi("MEMBER", [{ ...suggestion, evidence: [{ ...evidence,
      sourceState: "UNAVAILABLE", quote: null }] }]);
    const user = userEvent.setup();
    render(<ProjectDecisions projectId={projectId} />);
    expect(await screen.findByText(/Source unavailable/)).toBeInTheDocument();
    requests.mockImplementationOnce(async () => json({ token: "csrf-test" }));
    requests.mockImplementationOnce(async () => json({ code: "decision_changed" }, 409));
    await user.click(screen.getByRole("button", { name: "Reject" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(/changed/);
  });

  it("records a manual decision and submits a human supersession with CSRF", async () => {
    const confirmed = [{ id: "decision-1", title: "Use indigo",
      statement: "Use indigo for the fictional dashboard.", origin: "MANUAL", status: "ACTIVE",
      supersedesId: null, createdAt: "2026-01-03", evidence: [] }];
    const requests = stubApi("MEMBER", [], confirmed);
    const user = userEvent.setup();
    render(<ProjectDecisions projectId={projectId} />);
    await screen.findByText(confirmed[0].statement);
    const manual = screen.getByRole("heading", { name: "Record a manual decision" }).parentElement!;
    await user.type(within(manual).getByLabelText("Title"), "Use green");
    await user.type(within(manual).getByLabelText("Decision statement"), "Use green in the fictional dashboard.");
    await user.click(screen.getByRole("button", { name: "Create manual decision" }));
    expect(await screen.findByText(/Manual decision created/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Supersede" }));
    const replacement = screen.getByRole("heading", { name: /Replace “Use indigo”/ }).parentElement!;
    await user.type(within(replacement).getByLabelText("Title"), "Use teal");
    await user.type(within(replacement).getByLabelText("Decision statement"), "Use teal in the fictional dashboard.");
    await user.click(screen.getByRole("button", { name: "Save replacement" }));
    expect(await screen.findByText(/Replacement saved/)).toBeInTheDocument();
    expect(requests).toHaveBeenCalledWith(expect.stringContaining(`/decisions/decision-1/supersede`),
      expect.objectContaining({ method: "POST", credentials: "include",
        headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-test" }),
        body: JSON.stringify({ title: "Use teal", statement: "Use teal in the fictional dashboard." }) }));
  });
});
