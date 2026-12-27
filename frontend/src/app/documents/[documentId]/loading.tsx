import { Skeleton } from "@/components/ui/skeleton";

export default function Loading() {
  return <div role="status" aria-label="Loading sample document detail" className="space-y-5"><Skeleton className="h-20 w-full max-w-lg" /><Skeleton className="h-28 rounded-xl" /><div className="grid gap-4 xl:grid-cols-2"><Skeleton className="h-96 rounded-xl" /><Skeleton className="h-96 rounded-xl" /></div><span className="sr-only">Loading sample document detail…</span></div>;
}
