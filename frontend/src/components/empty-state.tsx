import Link from "next/link";
import { ArrowRight, Inbox } from "lucide-react";
import { Button } from "@/components/ui/button";

export function EmptyState({ title, description, action }: { title: string; description: string; action?: { label: string; href: string } }) {
  return <div className="flex min-h-44 flex-col items-center justify-center rounded-xl border border-dashed border-border bg-white/60 px-6 py-8 text-center">
    <span className="mb-3 flex size-10 items-center justify-center rounded-lg bg-secondary text-primary"><Inbox className="size-5" aria-hidden="true" /></span>
    <h3 className="text-sm font-semibold">{title}</h3>
    <p className="mt-1 max-w-sm text-sm leading-6 text-muted-foreground">{description}</p>
    {action && <Button variant="link" asChild className="mt-2"><Link href={action.href}>{action.label}<ArrowRight className="size-4" /></Link></Button>}
  </div>;
}
