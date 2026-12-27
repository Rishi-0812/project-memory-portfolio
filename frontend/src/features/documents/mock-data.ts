// Public demonstration fixtures only. These are not uploaded files or indexed project records.
export type DocumentStatus = "ready" | "processing" | "failed";
export type DocumentKind = "PDF" | "Markdown" | "TXT";

export type SamplePage = {
  number: number;
  heading: string;
  before: string;
  highlight?: string;
  after: string;
};

export type MockDocumentRecord = {
  id: string;
  projectId: string;
  name: string;
  title: string;
  kind: DocumentKind;
  status: DocumentStatus;
  updatedAt: string;
  updatedLabel: string;
  uploadedBy: string;
  sizeLabel: string;
  pageCount?: number;
  chunkCount?: number;
  statusDetail: string;
  previewPages: SamplePage[];
  suggestedDecision?: string;
};

export const mockDocumentRecords: MockDocumentRecord[] = [
  {
    id: "srs-v2", projectId: "atlas", name: "SRS v2.pdf",
    title: "Software Requirements Specification · Version 2", kind: "PDF", status: "ready",
    updatedAt: "2026-10-10", updatedLabel: "10 Oct 2026", uploadedBy: "Demo Member",
    sizeLabel: "1.8 MB", pageCount: 18, chunkCount: 36,
    statusDetail: "Sample text extracted and indexed",
    previewPages: [
      { number: 11, heading: "4.1 Checkout flow", before: "The checkout flow records a buyer's order and displays a final confirmation.", after: "Payment instructions are sent separately after the order is placed." },
      { number: 12, heading: "4.2 Payment processing", before: "In this fictional example, the team leaves online payment gateway work outside the first release.", highlight: "Buyers continue making payments through bank transfers for V1.", after: "The requirement remains outside the sample V1 delivery scope." },
    ],
    suggestedDecision: "Payment gateway excluded from V1",
  },
  {
    id: "client-meeting", projectId: "atlas", name: "Client meeting — 13 Jun.pdf",
    title: "Sample client meeting notes", kind: "PDF", status: "ready",
    updatedAt: "2026-10-09", updatedLabel: "9 Oct 2026", uploadedBy: "Sample teammate",
    sizeLabel: "640 KB", pageCount: 5, chunkCount: 12,
    statusDetail: "Sample text extracted and indexed",
    previewPages: [{ number: 1, heading: "Meeting summary", before: "The sample team reviewed the initial release scope and delivery milestones.", after: "Follow-up items will be reviewed at the next planning meeting." }],
  },
  {
    id: "architecture-notes", projectId: "atlas", name: "Architecture notes.md",
    title: "Architecture notes", kind: "Markdown", status: "processing",
    updatedAt: "2026-10-08", updatedLabel: "8 Oct 2026", uploadedBy: "Demo Member",
    sizeLabel: "4.6 KB", statusDetail: "Sample indexing is in progress",
    previewPages: [],
  },
  {
    id: "legacy-requirements", projectId: "atlas", name: "Legacy requirements.pdf",
    title: "Legacy requirements", kind: "PDF", status: "failed",
    updatedAt: "2026-10-07", updatedLabel: "7 Oct 2026", uploadedBy: "Sample teammate",
    sizeLabel: "2.1 MB", pageCount: 12, statusDetail: "Sample extraction failed; retry is unavailable in this preview",
    previewPages: [],
  },
  {
    id: "api-architecture", projectId: "atlas", name: "API architecture notes.pdf",
    title: "API architecture notes", kind: "PDF", status: "ready",
    updatedAt: "2026-10-06", updatedLabel: "6 Oct 2026", uploadedBy: "Demo Member",
    sizeLabel: "890 KB", pageCount: 14, chunkCount: 28,
    statusDetail: "Sample text extracted and indexed",
    previewPages: [{ number: 3, heading: "Versioning", before: "The fictional team uses path-based API versions for its public endpoints.", after: "The first version uses routes under /v1." }],
  },
  {
    id: "planning-meeting", projectId: "atlas", name: "Planning meeting.md",
    title: "Planning meeting", kind: "Markdown", status: "ready",
    updatedAt: "2026-10-05", updatedLabel: "5 Oct 2026", uploadedBy: "Sample teammate",
    sizeLabel: "4.2 KB", chunkCount: 8,
    statusDetail: "Sample text extracted and indexed",
    previewPages: [{ number: 1, heading: "Release planning", before: "The sample team discussed smaller releases and review windows.", after: "This text is illustrative rather than a retrieved project source." }],
  },
  {
    id: "technical-direction", projectId: "atlas", name: "Technical direction.txt",
    title: "Technical direction", kind: "TXT", status: "ready",
    updatedAt: "2026-10-04", updatedLabel: "4 Oct 2026", uploadedBy: "Demo Member",
    sizeLabel: "2.8 KB", chunkCount: 5,
    statusDetail: "Sample text extracted and indexed",
    previewPages: [{ number: 1, heading: "Service boundaries", before: "The example team keeps notification handling in the main application for now.", after: "A separate service can be reconsidered if usage grows." }],
  },
];

export function documentsForProject(projectId: string) {
  return mockDocumentRecords.filter((document) => document.projectId === projectId);
}

export function documentForProject(projectId: string, documentId: string) {
  return mockDocumentRecords.find((document) => document.projectId === projectId && document.id === documentId);
}
