"use client";

import { useRef, useState } from "react";
import { FileUp, Info, UploadCloud } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle, SheetTrigger } from "@/components/ui/sheet";

const maxPreviewBytes = 20 * 1024 * 1024;
const allowedExtensions = [".pdf", ".md", ".txt"];

type Selection = { name: string; size: string; issue?: string };

export function UploadPreview() {
  const [open, setOpen] = useState(false);
  const [selection, setSelection] = useState<Selection | null>(null);
  const inputRef = useRef<HTMLInputElement>(null);

  function clearSelection() {
    setSelection(null);
    if (inputRef.current) inputRef.current.value = "";
  }

  function selectFile(file?: File) {
    if (!file) return clearSelection();
    const extensionAllowed = allowedExtensions.some((extension) => file.name.toLowerCase().endsWith(extension));
    setSelection({
      name: file.name,
      size: `${(file.size / 1024 / 1024).toFixed(2)} MB`,
      issue: !extensionAllowed ? "Choose a PDF, Markdown, or TXT file for this preview."
        : file.size > maxPreviewBytes ? "This file exceeds the planned 20 MiB per-file limit." : undefined,
    });
  }

  return <Sheet open={open} onOpenChange={(nextOpen) => { setOpen(nextOpen); if (!nextOpen) clearSelection(); }}>
    <SheetTrigger asChild><Button size="lg" className="h-9 px-3.5"><UploadCloud className="size-4" aria-hidden="true" />Preview upload</Button></SheetTrigger>
    <SheetContent side="right" className="!w-full !max-w-md overflow-y-auto">
      <SheetHeader className="border-b border-border px-6 py-6 pr-14">
        <SheetTitle className="text-lg font-semibold">Upload preview</SheetTitle>
        <SheetDescription>Choose a local file to preview its name and size. The app does not read its contents, upload it, or store a copy.</SheetDescription>
      </SheetHeader>
      <div className="space-y-5 px-6">
        <div className="rounded-xl border border-dashed border-input bg-muted/60 p-6 text-center">
          <FileUp className="mx-auto mb-3 size-8 text-primary" aria-hidden="true" />
          <label htmlFor="preview-file" className="mb-2 block text-sm font-semibold">Choose a sample file</label>
          <input ref={inputRef} id="preview-file" type="file" accept=".pdf,.md,.txt,application/pdf,text/plain,text/markdown" className="block w-full text-sm file:mr-3 file:rounded-lg file:border file:border-border file:bg-white file:px-3 file:py-2 file:font-medium file:text-foreground hover:file:bg-muted" onChange={(event) => selectFile(event.target.files?.[0])} />
          <p className="mt-3 text-xs text-muted-foreground">PDF, Markdown, or TXT · Planned maximum: 20 MiB per file</p>
        </div>
        <div aria-live="polite">
          {selection ? <div className="rounded-lg border border-border bg-white p-4">
            <p className="break-all text-sm font-semibold">{selection.name}</p>
            <p className="mt-1 text-xs text-muted-foreground">{selection.size} · Local selection only</p>
            {selection.issue ? <p className="mt-3 text-sm font-medium text-destructive" role="alert">{selection.issue}</p> : <p className="mt-3 text-sm text-[#206b49]">This file fits the preview rules. Server-side validation is planned for a later phase.</p>}
            <Button variant="outline" size="sm" onClick={clearSelection} className="mt-4">Clear selection</Button>
          </div> : <p className="text-sm text-muted-foreground">No file selected.</p>}
        </div>
        <p className="flex gap-2 rounded-lg bg-secondary p-4 text-sm text-secondary-foreground"><Info className="mt-0.5 size-4 shrink-0" aria-hidden="true" />The real upload flow will require backend authorization, private storage, and safe processing. This preview provides none of those controls.</p>
      </div>
    </SheetContent>
  </Sheet>;
}
