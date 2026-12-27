import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "./app-shell";
import { OverviewPage } from "@/components/overview/overview-page";

vi.mock("next/navigation", () => ({ usePathname: () => "/" }));

beforeEach(() => {
  // Radix checks these browser APIs when its menu opens.
  Element.prototype.hasPointerCapture ??= () => false;
  Element.prototype.setPointerCapture ??= () => {};
  Element.prototype.releasePointerCapture ??= () => {};
  Element.prototype.scrollIntoView ??= () => {};
});

function renderOverview() {
  return render(<AppShell><OverviewPage /></AppShell>);
}

describe("frontend preview", () => {
  it("offers keyboard users a skip link and routes to each section", () => {
    renderOverview();

    expect(screen.getByRole("link", { name: "Skip to main content" })).toHaveAttribute("href", "#main-content");
    expect(screen.getByRole("main")).toHaveAttribute("id", "main-content");

    const navigation = screen.getByRole("navigation", { name: "Main navigation" });
    for (const [name, href] of [
      ["Overview", "/"], ["Documents", "/documents"], ["Ask Project", "/ask-project"],
      ["Decisions", "/decisions"], ["Activity", "/activity"], ["Members", "/members"],
    ]) {
      expect(within(navigation).getByRole("link", { name })).toHaveAttribute("href", href);
    }
    expect(screen.getByRole("link", { name: "Settings" })).toHaveAttribute("href", "/settings");
  });

  it("selects a demo project and shows its empty states", async () => {
    const user = userEvent.setup();
    renderOverview();

    expect(screen.getByRole("heading", { name: "Use URL path versioning for the public API" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /Select demo project\. Current project: Atlas Workspace/ }));
    const northstar = await screen.findByRole("menuitemradio", { name: /Northstar Demo/ });
    expect(northstar).toHaveAttribute("aria-checked", "false");
    await user.click(northstar);

    expect(screen.getByRole("button", { name: /Current project: Northstar Demo/ })).toBeInTheDocument();
    expect(screen.getByText("No suggestions to review")).toBeInTheDocument();
    expect(screen.getByText("No documents yet")).toBeInTheDocument();
    expect(screen.getByText("No activity yet")).toBeInTheDocument();
  });

  it("labels preview actions and static activity honestly", () => {
    renderOverview();

    expect(screen.getByRole("link", { name: "Documents preview" })).toHaveAttribute("href", "/documents");
    expect(screen.getByRole("link", { name: "Ask Project preview" })).toHaveAttribute("href", "/ask-project");
    expect(screen.getByText("Illustrative events, not live activity")).toBeInTheDocument();
  });
});
