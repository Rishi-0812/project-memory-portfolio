import { type DocumentStatus } from "@/features/documents/mock-data";

const styles: Record<DocumentStatus, string> = {
  ready: "bg-[#e7f6ed] text-[#206b49]",
  processing: "bg-[#fff5de] text-[#855515]",
  failed: "bg-[#fcedee] text-[#963636]",
};
const labels: Record<DocumentStatus, string> = { ready: "Ready", processing: "Processing", failed: "Failed" };

export function DocumentStatusBadge({ status }: { status: DocumentStatus }) {
  return <span className={`inline-flex rounded-full px-2.5 py-1 text-xs font-semibold ${styles[status]}`}>{labels[status]}</span>;
}
