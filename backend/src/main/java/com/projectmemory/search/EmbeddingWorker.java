package com.projectmemory.search;

import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
class EmbeddingWorker {
    private static final Logger LOG = LoggerFactory.getLogger(EmbeddingWorker.class);
    private final EmbeddingJobRepository jobs;
    private final EmbeddingProvider provider;
    private final EmbeddingSettings settings;
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "embedding-lease-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    EmbeddingWorker(EmbeddingJobRepository jobs, EmbeddingProvider provider, EmbeddingSettings settings) {
        this.jobs = jobs;
        this.provider = provider;
        this.settings = settings;
    }

    @Scheduled(initialDelayString = "${project-memory.embeddings.initial-delay-ms:10000}",
            fixedDelayString = "${project-memory.embeddings.poll-ms:5000}")
    void poll() {
        try { jobs.claim().ifPresent(this::process); }
        catch (DataAccessException failure) {
            LOG.warn("Embedding claim unavailable: {}", failure.getClass().getSimpleName());
        }
    }

    void process(EmbeddingJobRepository.Claim claim) {
        Instant deadline = Instant.now().plusSeconds(settings.deadlineSeconds());
        AtomicBoolean stale = new AtomicBoolean();
        var renewal = heartbeat.scheduleAtFixedRate(() -> {
            if (Instant.now().isAfter(deadline)) return;
            try { if (!jobs.renew(claim)) stale.set(true); }
            catch (RuntimeException failure) { stale.set(true); }
        }, 20, 20, TimeUnit.SECONDS);
        try {
            if (!settings.profileId().equals(claim.profileId())) {
                throw new EmbeddingFailure("MODEL_MISMATCH", false);
            }
            int after = -1;
            while (true) {
                if (stale.get()) return;
                if (!Instant.now().isBefore(deadline)) throw new EmbeddingFailure("TIME_LIMIT", false);
                var chunks = jobs.chunks(claim, after);
                if (chunks.isEmpty()) break;
                var batch = provider.embed(chunks.stream().map(EmbeddingJobRepository.Chunk::content).toList());
                EmbeddingValidator.validate(batch, chunks.size(), settings.dimensions());
                if (!jobs.bindDigest(claim, batch.digest())) {
                    throw new EmbeddingFailure("MODEL_MISMATCH", false);
                }
                if (stale.get() || !Instant.now().isBefore(deadline)) return;
                if (!jobs.write(claim, chunks, batch.vectors())) return;
                after = chunks.getLast().ordinal();
            }
            jobs.complete(claim);
        } catch (EmbeddingFailure failure) {
            recordFailure(claim, failure);
        } catch (RuntimeException failure) {
            LOG.warn("Embedding job failed for document {}: {}", claim.documentId(),
                    failure.getClass().getSimpleName());
            recordFailure(claim, new EmbeddingFailure("EMBEDDING_ERROR", true));
        } finally {
            renewal.cancel(false);
        }
    }

    private void recordFailure(EmbeddingJobRepository.Claim claim, EmbeddingFailure failure) {
        try { jobs.fail(claim, failure); }
        catch (DataAccessException unavailable) {
            LOG.warn("Could not record embedding failure for document {}: {}", claim.documentId(),
                    unavailable.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void close() { heartbeat.shutdownNow(); }
}
