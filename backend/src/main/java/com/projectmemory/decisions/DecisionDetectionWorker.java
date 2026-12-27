package com.projectmemory.decisions;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
class DecisionDetectionWorker {
    private static final Logger LOG = LoggerFactory.getLogger(DecisionDetectionWorker.class);
    private final DecisionJobRepository jobs;
    private final DecisionExtractionProvider extractor;
    private final DecisionSettings limits;
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "decision-lease-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    DecisionDetectionWorker(DecisionJobRepository jobs, DecisionExtractionProvider extractor,
            DecisionSettings limits) {
        this.jobs = jobs;
        this.extractor = extractor;
        this.limits = limits;
    }

    @Scheduled(initialDelayString = "${project-memory.decisions.initial-delay-ms:5000}",
            fixedDelayString = "${project-memory.decisions.poll-ms:5000}")
    void poll() {
        try { jobs.claim().ifPresent(this::process); }
        catch (DataAccessException failure) {
            LOG.warn("Decision job claim unavailable: {}", failure.getClass().getSimpleName());
        }
    }

    void process(DecisionJobRepository.Claim claim) {
        Instant deadline = Instant.now().plusSeconds(limits.deadlineSeconds());
        AtomicBoolean stale = new AtomicBoolean();
        var renewal = heartbeat.scheduleAtFixedRate(() -> {
            if (Instant.now().isAfter(deadline)) return;
            try { if (!jobs.renew(claim)) stale.set(true); }
            catch (RuntimeException failure) { stale.set(true); }
        }, 20, 20, TimeUnit.SECONDS);
        try {
            int after = -1;
            int processed = 0;
            List<DecisionCandidate> candidates = new ArrayList<>();
            while (true) {
                if (stale.get()) return;
                if (!Instant.now().isBefore(deadline)) throw new DecisionExtractionFailure("TIME_LIMIT", false);
                List<DecisionJobRepository.Chunk> batch = jobs.chunks(claim, after,
                        Math.min(8, limits.maxChunks() - processed + 1));
                if (batch.isEmpty()) break;
                if (processed + batch.size() > limits.maxChunks()) {
                    throw new DecisionExtractionFailure("LIMIT_EXCEEDED", false);
                }
                candidates.addAll(extractor.extract(batch));
                if (candidates.size() > 16) throw new DecisionExtractionFailure("LIMIT_EXCEEDED", false);
                processed += batch.size();
                after = batch.getLast().ordinal();
            }
            if (stale.get()) return;
            if (processed == 0) throw new DecisionExtractionFailure("SOURCE_CHANGED", false);
            if (!Instant.now().isBefore(deadline)) throw new DecisionExtractionFailure("TIME_LIMIT", false);
            jobs.complete(claim, candidates);
        } catch (DecisionExtractionFailure failure) {
            recordFailure(claim, failure.code(), failure.retryable());
        } catch (RuntimeException failure) {
            LOG.warn("Decision scan failed for job {}: {}", claim.jobId(),
                    failure.getClass().getSimpleName());
            recordFailure(claim, "PROCESSING_ERROR", true);
        } finally {
            renewal.cancel(false);
        }
    }

    private void recordFailure(DecisionJobRepository.Claim claim, String code, boolean retryable) {
        try { jobs.fail(claim, code, retryable); }
        catch (DataAccessException failure) {
            LOG.warn("Could not record decision failure for job {}: {}", claim.jobId(),
                    failure.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void close() { heartbeat.shutdownNow(); }
}
