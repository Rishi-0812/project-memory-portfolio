package com.projectmemory.search;

import java.util.List;
import java.util.UUID;

record SearchResponse(String state, List<Hit> hits, int readyDocuments,
        int pendingDocuments, int failedDocuments) {
    record Hit(UUID documentId, String filename, int pageNumber, UUID chunkId,
            String snippet, double similarity, String citationRef) { }
}
