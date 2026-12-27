package com.projectmemory.documents;

import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.unit.DataSize;

@Service
class DocumentProcessingWorker {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentProcessingWorker.class);
    private final DocumentProcessingRepository jobs;
    private final DocumentStorage storage;
    private final PdfTextExtractor extractor;
    private final DocumentChunker chunker;
    private final ProcessingSettings limits;
    private final long maxBytes;
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "document-lease-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    DocumentProcessingWorker(DocumentProcessingRepository jobs, DocumentStorage storage,
            PdfTextExtractor extractor, DocumentChunker chunker, ProcessingSettings limits,
            @Value("${project-memory.documents.max-size}") DataSize maxSize) {
        this.jobs = jobs;
        this.storage = storage;
        this.extractor = extractor;
        this.chunker = chunker;
        this.limits = limits;
        this.maxBytes = maxSize.toBytes();
        if (maxBytes < 1 || maxBytes >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Document byte limit exceeds the in-memory processor capacity.");
        }
    }

    @Scheduled(initialDelayString = "${project-memory.documents.processing.initial-delay-ms:5000}",
            fixedDelayString = "${project-memory.documents.processing.poll-ms:5000}")
    void poll() {
        try { jobs.claim().ifPresent(this::process); }
        catch (DataAccessException failure) {
            LOG.warn("Document processing claim unavailable: {}", failure.getClass().getSimpleName());
        }
    }

    void process(DocumentProcessingRepository.Claim claim) {
        Instant deadline = Instant.now().plusSeconds(limits.deadlineSeconds());
        AtomicBoolean stale = new AtomicBoolean();
        var renewal = heartbeat.scheduleAtFixedRate(() -> {
            if (Instant.now().isAfter(deadline)) return;
            try { if (!jobs.renew(claim)) stale.set(true); }
            catch (RuntimeException failure) { stale.set(true); }
        }, 20, 20, TimeUnit.SECONDS);
        try {
            byte[] pdf;
            try (var input = storage.open(claim.storageKey())) {
                pdf = input.readNBytes(Math.toIntExact(maxBytes + 1));
            }
            if (pdf.length > maxBytes) throw new ProcessingFailure("LIMIT_EXCEEDED", false);
            var pages = extractor.extract(pdf, limits, deadline, () -> {
                if (stale.get()) throw new StaleLease();
            });
            if (stale.get()) throw new StaleLease();
            if (!Instant.now().isBefore(deadline)) throw new ProcessingFailure("TIME_LIMIT", false);
            var chunks = chunker.split(pages, limits);
            if (stale.get()) throw new StaleLease();
            if (!Instant.now().isBefore(deadline)) throw new ProcessingFailure("TIME_LIMIT", false);
            jobs.complete(claim, chunks);
        } catch (StaleLease ignored) {
            // An expired or replaced lease cannot publish chunks.
        } catch (IOException failure) {
            recordFailure(claim, new ProcessingFailure("STORAGE_UNAVAILABLE", true));
        } catch (ProcessingFailure failure) {
            recordFailure(claim, failure);
        } catch (RuntimeException failure) {
            LOG.warn("Document processing failed for document {}: {}", claim.documentId(),
                    failure.getClass().getSimpleName());
            recordFailure(claim, new ProcessingFailure("PROCESSING_ERROR", true));
        } finally {
            renewal.cancel(false);
        }
    }

    private void recordFailure(DocumentProcessingRepository.Claim claim, ProcessingFailure failure) {
        try { jobs.fail(claim, failure); }
        catch (DataAccessException unavailable) {
            LOG.warn("Could not record processing failure for document {}: {}", claim.documentId(),
                    unavailable.getClass().getSimpleName());
            // The lease expires; a future claim recovers the job.
        }
    }

    @PreDestroy
    void close() { heartbeat.shutdownNow(); }

    private static final class StaleLease extends RuntimeException { }
}
