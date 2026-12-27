package com.projectmemory.documents;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;

import com.projectmemory.projects.ProjectAuthorization;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class DocumentServiceTest {
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final DocumentStorage storage = mock(DocumentStorage.class);
    private final ProjectAuthorization projects = mock(ProjectAuthorization.class);
    private final DocumentService service = new DocumentService(documents, storage, projects, DataSize.ofMegabytes(20));
    private final UUID actor = UUID.randomUUID();
    private final UUID project = UUID.randomUUID();

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private MockMultipartFile valid() throws IOException {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(output);
            return new MockMultipartFile("file", "fictional.pdf", "application/pdf", output.toByteArray());
        }
    }

    @Test
    void storageFailureLeavesNoMetadata() throws Exception {
        doThrow(new IOException("private disk failed")).when(storage).write(anyString(), any(byte[].class));
        assertThatThrownBy(() -> service.upload(actor, project, valid()))
                .isInstanceOf(DocumentProblem.class)
                .satisfies(failure -> assertThat(((DocumentProblem) failure).status())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verify(documents, never()).insert(any(), any(), anyString(), anyString(), anyLong(), any());
    }

    @Test
    void databaseFailureSchedulesStoredFileCleanupOnRollback() throws Exception {
        TransactionSynchronizationManager.initSynchronization();
        doThrow(new DataAccessResourceFailureException("database failed")).when(documents)
                .insert(any(), eq(project), anyString(), anyString(), anyLong(), eq(actor));
        assertThatThrownBy(() -> service.upload(actor, project, valid()))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
        TransactionSynchronizationManager.getSynchronizations().getFirst()
                .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(storage).delete(anyString());
    }

    @Test
    void failedRollbackCleanupDoesNotReplaceTheDatabaseError() throws Exception {
        TransactionSynchronizationManager.initSynchronization();
        doThrow(new DataAccessResourceFailureException("database failed")).when(documents)
                .insert(any(), eq(project), anyString(), anyString(), anyLong(), eq(actor));
        doThrow(new IOException("private disk failed")).when(storage).delete(anyString());
        assertThatThrownBy(() -> service.upload(actor, project, valid()))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThatCode(() -> TransactionSynchronizationManager.getSynchronizations().getFirst()
                .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK)).doesNotThrowAnyException();
        verify(storage).delete(anyString());
    }
}
