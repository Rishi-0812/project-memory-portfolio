import Link from "next/link";
import { Button } from "@/components/ui/button";
import { EmptyState } from "@/components/empty-state";

export default function NotFound() {
  return <div className="space-y-5"><EmptyState title="Sample document not found" description="This preview only has the document IDs shown in the sample library." /><Button variant="outline" asChild><Link href="/documents">Back to Documents</Link></Button></div>;
}
