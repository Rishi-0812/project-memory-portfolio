import { Skeleton } from "@/components/ui/skeleton";

export default function Loading() {
  return <div role="status" aria-label="Loading documents preview" className="space-y-5"><Skeleton className="h-20 w-full max-w-lg" /><Skeleton className="h-28 rounded-xl" /><Skeleton className="h-20 rounded-xl" /><Skeleton className="h-72 rounded-xl" /><span className="sr-only">Loading documents preview…</span></div>;
}
