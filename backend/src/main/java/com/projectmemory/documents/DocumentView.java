package com.projectmemory.documents;

import java.time.Instant;
import java.util.UUID;

public record DocumentView(UUID id, UUID projectId, String originalFilename, String contentType,
        long sizeBytes, UUID uploadedBy, Instant createdAt, String processingStatus,
        Instant processedAt, boolean retryEligible) {
    public DocumentView(UUID id, UUID projectId, String originalFilename, String contentType,
            long sizeBytes, UUID uploadedBy, Instant createdAt) {
        this(id, projectId, originalFilename, contentType, sizeBytes, uploadedBy, createdAt,
                "PENDING", null, false);
    }
}
