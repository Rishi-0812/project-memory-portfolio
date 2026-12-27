package com.projectmemory.decisions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class DecisionDtos {
    private DecisionDtos() { }

    record Scan(UUID id, UUID documentId, String status, String lastErrorCode,
            int candidateCount, Instant createdAt) { }
    record Evidence(UUID documentId, UUID chunkId, int pageNumber, String quote,
            String sourceState) { }
    record Suggestion(UUID id, UUID documentId, String title, String statement,
            String classification, String status, int version, Instant createdAt,
            List<Evidence> evidence) { }
    record Decision(UUID id, String title, String statement, String origin, String status,
            UUID supersedesId, Instant createdAt, List<Evidence> evidence) { }
    record Review(String title, String statement, Integer version, String reason,
            UUID supersedesId) { }
    record Create(String title, String statement, List<EvidenceInput> evidence) { }
    record Supersede(String title, String statement, List<EvidenceInput> evidence) { }
    record EvidenceInput(UUID documentId, UUID chunkId, Integer pageNumber, String quote) { }
}
