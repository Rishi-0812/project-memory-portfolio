import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "@/components/app-shell/app-shell";
import { DocumentsPage } from "./documents-page";
import { DocumentDetail } from "./document-detail";

const route = vi.hoisted(() => ({ pathname: "/documents" }));
vi.mock("next/navigation", () => ({ usePathname: () => route.pathname }));

beforeEach(() => {
  route.pathname = "/documents";
  Element.prototype.hasPointerCapture ??= () => false;
  Element.prototype.setPointerCapture ??= () => {};
  Element.prototype.releasePointerCapture ??= () => {};
  Element.prototype.scrollIntoView ??= () => {};
});

function renderDocuments() {
  return render(<AppShell><DocumentsPage /></AppShell>);
}

describe("Documents preview", () => {
  it("renders the sample document list with meaningful statuses", () => {
    renderDocuments();

    const library = screen.getByRole("region", { name: /All documents/ });
    expect(within(library).getAllByRole("listitem")).toHaveLength(7);
    expect(within(library).getByRole("heading", { name: "SRS v2.pdf" })).toBeInTheDocument();
    expect(within(library).getByText("Processing")).toBeInTheDocument();
    expect(within(library).getByText("Failed")).toBeInTheDocument();
    expect(screen.getByText(/Everything below is sample data/)).toBeInTheDocument();
  });

  it("searches, filters by status, sorts, and recovers from no matches", async () => {
    const user = userEvent.setup();
    renderDocuments();

    await user.type(screen.getByRole("searchbox", { name: "Search sample documents" }), "architecture");
    expect(screen.getByRole("heading", { name: "Architecture notes.md" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "SRS v2.pdf" })).not.toBeInTheDocument();
    await user.selectOptions(screen.getByRole("combobox", { name: "Filter by status" }), "failed");
    expect(screen.getByText("No matching sample documents")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Clear filters" }));
    await user.selectOptions(screen.getByRole("combobox", { name: "Sort documents" }), "name");
    const names = within(screen.getByRole("region", { name: /All documents/ })).getAllByRole("heading", { level: 3 }).map((heading) => heading.textContent);
    expect(names[0]).toBe("API architecture notes.pdf");
    expect(names).toHaveLength(7);
  });

  it("links to a dynamic detail route and displays the selected sample", async () => {
    const user = userEvent.setup();
    const rendered = renderDocuments();
    expect(screen.getByRole("link", { name: "Open sample document SRS v2.pdf" })).toHaveAttribute("href", "/documents/srs-v2");

    rendered.rerender(<AppShell><DocumentDetail documentId="srs-v2" /></AppShell>);
    expect(screen.getByRole("heading", { name: "Software Requirements Specification · Version 2" })).toBeInTheDocument();
    expect(screen.getByText("Page 11 of 18 · illustrative")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Next sample page" }));
    expect(screen.getByRole("heading", { name: "4.2 Payment processing" })).toBeInTheDocument();
    expect(screen.getByText("Pending human review · sample")).toBeInTheDocument();
  });

  it("shows an empty library when the empty demo project is selected", async () => {
    const user = userEvent.setup();
    renderDocuments();
    await user.click(screen.getByRole("button", { name: /Select demo project\. Current project: Atlas Workspace/ }));
    await user.click(await screen.findByRole("menuitemradio", { name: /Northstar Demo/ }));
    expect(screen.getByText("No sample documents in this project")).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "SRS v2.pdf" })).not.toBeInTheDocument();
  });

  it("previews a local file selection without offering an upload", async () => {
    const user = userEvent.setup({ applyAccept: false });
    renderDocuments();
    await user.click(screen.getByRole("button", { name: "Preview upload" }));

    const sheet = screen.getByRole("dialog", { name: "Upload preview" });
    const fileInput = within(sheet).getByLabelText("Choose a sample file");
    await user.upload(fileInput, new File(["sample content"], "sample.md", { type: "text/markdown" }));
    expect(within(sheet).getByText("sample.md")).toBeInTheDocument();
    expect(within(sheet).getByText(/Local selection only/)).toBeInTheDocument();
    expect(within(sheet).getByText(/does not read its contents, upload it, or store a copy/)).toBeInTheDocument();
    expect(within(sheet).queryByRole("button", { name: /^Upload$/ })).not.toBeInTheDocument();

    await user.upload(fileInput, new File(["not supported"], "sample.exe", { type: "application/octet-stream" }));
    expect(within(sheet).getByRole("alert")).toHaveTextContent("Choose a PDF, Markdown, or TXT file");
  });
});
