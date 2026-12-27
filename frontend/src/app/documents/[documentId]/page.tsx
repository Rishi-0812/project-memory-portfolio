import { notFound } from "next/navigation";
import { DocumentDetail } from "@/components/documents/document-detail";
import { mockDocumentRecords } from "@/features/documents/mock-data";

export function generateStaticParams() {
  return mockDocumentRecords.map((document) => ({ documentId: document.id }));
}

export default async function Page({ params }: { params: Promise<{ documentId: string }> }) {
  const { documentId } = await params;
  if (!mockDocumentRecords.some((document) => document.id === documentId)) notFound();
  return <DocumentDetail documentId={documentId} />;
}
