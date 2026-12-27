package com.projectmemory.documents;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

class DocumentPurgeServiceTest {
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final DocumentStorage storage = mock(DocumentStorage.class);
    private final DocumentPurgeService purge = new DocumentPurgeService(documents, storage);

    @Test
    void failedDeleteKeepsPendingRowForLaterRetry() throws Exception {
        UUID id = UUID.randomUUID();
        String key = UUID.randomUUID().toString().replace("-", "") + ".pdf";
        when(documents.pending(50)).thenReturn(List.of(new DocumentRepository.PendingPurge(id, key)));
        doThrow(new IOException("disk unavailable")).doNothing().when(storage).delete(key);
        purge.purgeOne(id);
        verify(documents).markPurgeAttempt(id);
        verify(documents, never()).finishPurge(id);
        purge.retryPending();
        verify(documents, org.mockito.Mockito.times(2)).markPurgeAttempt(id);
        verify(documents).finishPurge(id);
    }
}
