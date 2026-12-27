package com.projectmemory.decisions;

import java.util.List;
import java.util.UUID;

record DecisionCandidate(String title, String statement, String classification,
        String hash, List<Source> evidence) {
    record Source(UUID chunkId, int pageNumber, String quote) { }
}
