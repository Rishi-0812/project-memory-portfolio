// Demonstration content only. No project records, permissions, or security state exist yet.
export type MockDecision = {
  id: string;
  title: string;
  excerpt: string;
  source: string;
  date: string;
};

export type MockDocument = {
  name: string;
  kind: "PDF" | "MD" | "TXT";
  detail: string;
  date: string;
};

export type MockActivity = {
  action: string;
  detail: string;
  time: string;
};

export type MockProject = {
  id: string;
  name: string;
  initials: string;
  sampleRole: "OWNER" | "MEMBER" | "VIEWER";
  documentCount: number;
  reviewCount: number;
  activeDecisionCount: number;
  lastIndexed: string;
  decisions: MockDecision[];
  documents: MockDocument[];
  activity: MockActivity[];
};

export const mockProjects: MockProject[] = [
  {
    id: "atlas",
    name: "Atlas Workspace",
    initials: "A",
    sampleRole: "OWNER",
    documentCount: 7,
    reviewCount: 6,
    activeDecisionCount: 18,
    lastIndexed: "Oct 10, 2026",
    decisions: [
      { id: "api-versioning", title: "Use URL path versioning for the public API", excerpt: "The team agreed to use /v1 routes to keep client migrations predictable.", source: "API architecture notes.pdf", date: "Oct 10, 2026" },
      { id: "release-cadence", title: "Adopt a two-week release cadence", excerpt: "Smaller, regular releases will make changes easier to review and roll back.", source: "Planning meeting.md", date: "Oct 9, 2026" },
      { id: "service-boundary", title: "Keep the notification service within the main application", excerpt: "The current scale does not justify a separate service boundary.", source: "Technical direction.txt", date: "Oct 7, 2026" },
    ],
    documents: [
      { name: "API architecture notes.pdf", kind: "PDF", detail: "Architecture · 14 pages", date: "Oct 10, 2026" },
      { name: "Planning meeting.md", kind: "MD", detail: "Meeting notes · 4.2 KB", date: "Oct 9, 2026" },
      { name: "Technical direction.txt", kind: "TXT", detail: "Decisions · 2.8 KB", date: "Oct 7, 2026" },
    ],
    activity: [
      { action: "Decision suggestion created", detail: "Use URL path versioning for the public API", time: "Oct 10, 2026" },
      { action: "Document added", detail: "API architecture notes.pdf", time: "Oct 10, 2026" },
      { action: "Decision confirmed", detail: "Use PostgreSQL for project data", time: "Oct 9, 2026" },
    ],
  },
  {
    id: "northstar",
    name: "Northstar Demo",
    initials: "N",
    sampleRole: "MEMBER",
    documentCount: 0,
    reviewCount: 0,
    activeDecisionCount: 0,
    lastIndexed: "Never",
    decisions: [],
    documents: [],
    activity: [],
  },
];
