package com.projectmemory.decisions;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DecisionDetectionWorkerTest {
    private final DecisionJobRepository jobs = mock(DecisionJobRepository.class);
    private final DecisionExtractionProvider extractor = mock(DecisionExtractionProvider.class);
    private final DecisionJobRepository.Claim claim = new DecisionJobRepository.Claim(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

    @Test void excessChunksFailWithoutPublishingPartialCandidates() {
        DecisionDetectionWorker worker = new DecisionDetectionWorker(jobs, extractor,
                new DecisionSettings(1, 60));
        try {
            when(jobs.chunks(claim, -1, 2)).thenReturn(List.of(
                    new DecisionJobRepository.Chunk(UUID.randomUUID(), 0, 1, "First fictional chunk"),
                    new DecisionJobRepository.Chunk(UUID.randomUUID(), 1, 1, "Second fictional chunk")));
            worker.process(claim);
            verify(jobs).fail(claim, "LIMIT_EXCEEDED", false);
            verify(jobs, never()).complete(org.mockito.ArgumentMatchers.eq(claim), anyList());
            verify(extractor, never()).extract(anyList());
        } finally { worker.close(); }
    }

    @Test void modelFailureIsRetryableAndDoesNotPublish() {
        DecisionDetectionWorker worker = new DecisionDetectionWorker(jobs, extractor,
                new DecisionSettings(2, 60));
        try {
            var chunk = new DecisionJobRepository.Chunk(UUID.randomUUID(), 0, 1,
                    "The fictional team decided to use blue.");
            when(jobs.chunks(claim, -1, 3)).thenReturn(List.of(chunk));
            when(extractor.extract(List.of(chunk)))
                    .thenThrow(new DecisionExtractionFailure("OLLAMA_UNAVAILABLE", true));
            worker.process(claim);
            verify(jobs).fail(claim, "OLLAMA_UNAVAILABLE", true);
            verify(jobs, never()).complete(org.mockito.ArgumentMatchers.eq(claim), anyList());
        } finally { worker.close(); }
    }
}
