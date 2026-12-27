import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ProjectDocuments } from "./project-documents";

const projectId = "00000000-0000-0000-0000-000000000010";
const documentId = "00000000-0000-0000-0000-000000000020";
const project = { id: projectId, name: "Atlas", description: "Fictional test project", role: "OWNER", createdAt: "2026-01-01", updatedAt: "2026-01-01" };
const documentItem = { id: documentId, projectId, originalFilename: "fictional-plan.pdf", contentType: "application/pdf", sizeBytes: 1024, uploadedBy: "00000000-0000-0000-0000-000000000001", createdAt: "2026-01-02T00:00:00Z", processingStatus: "PENDING", processedAt: null, retryEligible: false };

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));
vi.mock("@/features/auth/auth-context", () => ({ useAuth: () => ({ state: { status: "authenticated", user: { id: "owner", email: "owner@example.test" } }, refresh: vi.fn() }) }));

function json(value: unknown, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: { "Content-Type": "application/json" } });
}

function stubApi(role = "OWNER", items = [documentItem]) {
  const requests = vi.fn(async (url: string, init?: RequestInit) => {
    if (url.endsWith("/api/auth/csrf")) return json({ token: "csrf-test" });
    if (url.endsWith(`/api/projects/${projectId}/documents`) && init?.method === "POST") return json(documentItem, 201);
    if (url.endsWith(`/api/projects/${projectId}/documents/${documentId}`) && init?.method === "DELETE") return new Response(null, { status: 202 });
    if (url.endsWith(`/api/projects/${projectId}/documents/${documentId}/processing/retry`) && init?.method === "POST") return json(documentItem, 202);
    if (url.endsWith(`/api/projects/${projectId}/documents/${documentId}/download`)) return new Response("%PDF-fictional", { headers: { "Content-Type": "application/pdf" } });
    if (url.endsWith(`/api/projects/${projectId}/documents`)) return json(items);
    if (url.endsWith(`/api/projects/${projectId}`)) return json({ ...project, role });
    if (url.endsWith("/api/projects")) return json([{ ...project, role }]);
    throw new Error(`Unexpected request: ${url}`);
  });
  vi.stubGlobal("fetch", requests);
  return requests;
}

beforeEach(() => vi.stubGlobal("confirm", vi.fn(() => true)));
afterEach(() => { vi.unstubAllGlobals(); vi.restoreAllMocks(); });

describe("real project documents", () => {
  it("lists project PDFs and hides upload and delete from a viewer", async () => {
    stubApi("VIEWER");
    render(<ProjectDocuments projectId={projectId} />);
    expect(await screen.findByRole("link", { name: "fictional-plan.pdf" })).toHaveAttribute("href", `/projects/${projectId}/documents/${documentId}`);
    expect(screen.getByRole("button", { name: "Download" })).toBeInTheDocument();
    expect(screen.queryByLabelText("PDF file")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Delete" })).not.toBeInTheDocument();
  });

  it("uploads a selected PDF as multipart data with a CSRF token and session cookie", async () => {
    const requests = stubApi();
    const user = userEvent.setup();
    render(<ProjectDocuments projectId={projectId} />);
    await screen.findByRole("heading", { name: "Documents" });
    const file = new File(["%PDF-fictional"], "fictional-plan.pdf", { type: "application/pdf" });
    await user.upload(screen.getByLabelText("PDF file"), file);
    expect(screen.getByText(/Selected: fictional-plan.pdf/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Upload PDF" }));
    expect(await screen.findByText("PDF uploaded. Only project members can access it.")).toBeInTheDocument();
    const call = requests.mock.calls.find(([url, init]) => url.endsWith("/documents") && init?.method === "POST")!;
    expect(call[1]).toEqual(expect.objectContaining({ method: "POST", credentials: "include" }));
    expect(call[1]?.headers).toEqual(expect.objectContaining({ "X-CSRF-TOKEN": "csrf-test" }));
    expect(call[1]?.headers).not.toHaveProperty("Content-Type");
    expect((call[1]?.body as FormData).get("file")).toBeInstanceOf(File);
  });

  it("downloads an authorized PDF and requests owner deletion", async () => {
    const requests = stubApi();
    const createObjectURL = vi.fn(() => "blob:fictional");
    vi.stubGlobal("URL", { ...URL, createObjectURL, revokeObjectURL: vi.fn() });
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
    const user = userEvent.setup();
    render(<ProjectDocuments projectId={projectId} />);
    const row = (await screen.findByRole("link", { name: "fictional-plan.pdf" })).closest("li")!;
    await user.click(within(row).getByRole("button", { name: "Download" }));
    expect(await screen.findByText("Download started for fictional-plan.pdf.")).toBeInTheDocument();
    expect(createObjectURL).toHaveBeenCalled();
    await user.click(within(row).getByRole("button", { name: "Delete" }));
    expect(await screen.findByText(/Deletion requested/)).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "fictional-plan.pdf" })).not.toBeInTheDocument();
    expect(requests).toHaveBeenCalledWith(expect.stringContaining(`/${documentId}`),
      expect.objectContaining({ method: "DELETE", credentials: "include", headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-test" }) }));
  });

  it("shows empty, validation, and server failure states", async () => {
    const requests = stubApi("MEMBER", []);
    const user = userEvent.setup({ applyAccept: false });
    render(<ProjectDocuments projectId={projectId} />);
    expect(await screen.findByText("No PDFs have been uploaded to this project yet.")).toBeInTheDocument();
    await user.upload(screen.getByLabelText("PDF file"), new File(["hello"], "notes.txt", { type: "text/plain" }));
    expect(screen.getByRole("alert")).toHaveTextContent("Choose a PDF file.");
    requests.mockImplementationOnce(async () => json({ token: "csrf-test" }));
    requests.mockImplementationOnce(async () => json({ code: "invalid_pdf" }, 422));
    await user.upload(screen.getByLabelText("PDF file"), new File(["invalid"], "broken.pdf", { type: "application/pdf" }));
    await user.click(screen.getByRole("button", { name: "Upload PDF" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("empty, invalid, or encrypted");
  });

  it("shows an unavailable project without rendering private documents", async () => {
    const requests = vi.fn(async (url: string) => url.endsWith(`/api/projects/${projectId}`)
      ? json({ code: "project_not_found" }, 404) : json([]));
    vi.stubGlobal("fetch", requests);
    render(<ProjectDocuments projectId={projectId} />);
    expect(await screen.findByRole("alert")).toHaveTextContent("unavailable");
    expect(screen.queryByRole("heading", { name: "Documents" })).not.toBeInTheDocument();
    await waitFor(() => expect(requests).toHaveBeenCalled());
  });

  it("shows processing states and permits only eligible member retry with CSRF", async () => {
    const failed = { ...documentItem, processingStatus: "FAILED", retryEligible: true };
    const requests = stubApi("MEMBER", [failed]);
    const user = userEvent.setup();
    render(<ProjectDocuments projectId={projectId} />);
    expect(await screen.findByText("Processing: Failed")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Retry processing" }));
    expect(await screen.findByText("Processing queued again for fictional-plan.pdf.")).toBeInTheDocument();
    expect(screen.getByText("Processing: Pending")).toBeInTheDocument();
    expect(requests).toHaveBeenCalledWith(expect.stringContaining("/processing/retry"),
      expect.objectContaining({ method: "POST", credentials: "include", headers: expect.objectContaining({ "X-CSRF-TOKEN": "csrf-test" }) }));
  });

  it("shows no-text state and hides retry from a viewer", async () => {
    stubApi("VIEWER", [{ ...documentItem, processingStatus: "NO_TEXT", retryEligible: true }]);
    render(<ProjectDocuments projectId={projectId} />);
    expect(await screen.findByText(/No extractable text/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Retry processing" })).not.toBeInTheDocument();
  });

  it("keeps a failed document visible when the server rejects a retry cooldown", async () => {
    const requests = stubApi("MEMBER", [{ ...documentItem, processingStatus: "FAILED", retryEligible: true }]);
    const user = userEvent.setup();
    render(<ProjectDocuments projectId={projectId} />);
    expect(await screen.findByText("Processing: Failed")).toBeInTheDocument();
    requests.mockImplementationOnce(async () => json({ token: "csrf-test" }));
    requests.mockImplementationOnce(async () => json({ code: "document_retry_cooldown" }, 429));
    await user.click(screen.getByRole("button", { name: "Retry processing" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Wait five minutes");
    expect(screen.getByText("Processing: Failed")).toBeInTheDocument();
  });
});
