package com.projectmemory.documents;

import java.io.IOException;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentProcessingWorkerTest {
    @Test
    void unavailablePrivateFileRecordsOnlyARecoverableCode() throws Exception {
        var jobs = mock(DocumentProcessingRepository.class);
        var storage = mock(DocumentStorage.class);
        var claim = new DocumentProcessingRepository.Claim(UUID.randomUUID(), UUID.randomUUID(),
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.pdf", UUID.randomUUID());
        when(storage.open(claim.storageKey())).thenThrow(new IOException("sensitive path must stay private"));
        var worker = new DocumentProcessingWorker(jobs, storage, new PdfTextExtractor(),
                new DocumentChunker(), new ProcessingSettings(20, 1000, 20, 100, 10, 60),
                DataSize.ofMegabytes(20));
        try {
            worker.process(claim);
            var failure = org.mockito.ArgumentCaptor.forClass(ProcessingFailure.class);
            verify(jobs).fail(org.mockito.ArgumentMatchers.eq(claim), failure.capture());
            assertThat(failure.getValue().code()).isEqualTo("STORAGE_UNAVAILABLE");
            assertThat(failure.getValue().retryable()).isTrue();
        } finally { worker.close(); }
    }
}
