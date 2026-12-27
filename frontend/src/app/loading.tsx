import { Skeleton } from "@/components/ui/skeleton";

export default function Loading() {
  return <div className="space-y-7" role="status" aria-label="Loading project page"><div className="space-y-3"><Skeleton className="h-4 w-28" /><Skeleton className="h-9 w-full max-w-md" /><Skeleton className="h-4 w-full max-w-sm" /></div><div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">{Array.from({ length: 4 }, (_, index) => <Skeleton key={index} className="h-36 rounded-xl" />)}</div><Skeleton className="h-64 rounded-xl" /><span className="sr-only">Loading…</span></div>;
}
