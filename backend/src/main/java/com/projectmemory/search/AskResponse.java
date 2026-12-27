package com.projectmemory.search;

import java.util.List;
import java.util.UUID;

record AskResponse(String state, String message, boolean indexing, List<Segment> segments) {
    static AskResponse insufficient(boolean indexing) {
        return new AskResponse("INSUFFICIENT_EVIDENCE",
                indexing ? "Some documents are still indexing. I cannot answer reliably from the available evidence."
                        : "I could not find enough project evidence to answer reliably.",
                indexing, List.of());
    }

    record Segment(String text, List<Citation> citations) { }
    record Citation(UUID documentId, String filename, int pageNumber, UUID chunkId,
            String citationRef, String quote) { }
}
