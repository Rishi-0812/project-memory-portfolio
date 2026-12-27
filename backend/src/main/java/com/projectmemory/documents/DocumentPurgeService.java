package com.projectmemory.documents;

import java.io.IOException;
import java.util.UUID;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Idempotent retry path for files left after an interrupted delete. */
@Service
public class DocumentPurgeService {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentPurgeService.class);
    private final DocumentRepository documents;
    private final DocumentStorage storage;

    DocumentPurgeService(DocumentRepository documents, DocumentStorage storage) {
        this.documents = documents;
        this.storage = storage;
    }

    public void purgeOne(UUID id) {
        try {
            documents.pending(50).stream().filter(item -> item.id().equals(id)).findFirst().ifPresent(this::purge);
        } catch (RuntimeException failure) {
            // The committed deletion request remains pending for the scheduled retry.
            LOG.warn("Document purge lookup failed for document {}: {}", id, failure.getClass().getSimpleName());
        }
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void retryPending() {
        documents.pending(50).forEach(this::purge);
    }

    private void purge(DocumentRepository.PendingPurge pending) {
        try {
            documents.markPurgeAttempt(pending.id());
            storage.delete(pending.key());
            documents.finishPurge(pending.id());
        } catch (IOException | RuntimeException failure) {
            // The row stays pending and hidden; a later run retries. Avoid logging paths or content.
            LOG.warn("Document purge pending for document {}: {}", pending.id(), failure.getClass().getSimpleName());
        }
    }
}
