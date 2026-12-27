package com.projectmemory.documents;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import com.projectmemory.projects.ProjectAuthorization;

@Service
public class DocumentService {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentService.class);
    private final DocumentRepository documents;
    private final DocumentStorage storage;
    private final ProjectAuthorization projects;
    private final long maxBytes;

    DocumentService(DocumentRepository documents, DocumentStorage storage, ProjectAuthorization projects,
            @Value("${project-memory.documents.max-size}") DataSize maxSize) {
        this.documents = documents;
        this.storage = storage;
        this.projects = projects;
        this.maxBytes = maxSize.toBytes();
    }

    @Transactional
    public DocumentView upload(UUID actor, UUID projectId, MultipartFile file) {
        projects.requireUpload(actor, projectId);
        String filename = filename(file == null ? null : file.getOriginalFilename(), projectId);
        if (file.isEmpty()) throw problem(HttpStatus.UNPROCESSABLE_CONTENT, "empty_pdf",
                "Choose a non-empty PDF.", projectId, "DOCUMENT_UPLOAD");
        if (!"application/pdf".equalsIgnoreCase(file.getContentType())) {
            throw problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_document_type",
                    "Only PDF files are supported.", projectId, "DOCUMENT_UPLOAD");
        }
        if (file.getSize() > maxBytes) throw tooLarge(projectId);
        byte[] bytes;
        try (InputStream input = file.getInputStream()) {
            bytes = boundedRead(input, maxBytes, projectId);
        } catch (IOException failure) {
            throw problem(HttpStatus.SERVICE_UNAVAILABLE, "document_storage_unavailable",
                    "Document upload is temporarily unavailable.", projectId, "DOCUMENT_UPLOAD");
        }
        validatePdf(bytes, projectId);
        UUID id = UUID.randomUUID();
        String key = UUID.randomUUID().toString().replace("-", "") + ".pdf";
        try {
            storage.write(key, bytes);
        } catch (IOException failure) {
            throw problem(HttpStatus.SERVICE_UNAVAILABLE, "document_storage_unavailable",
                    "Document upload is temporarily unavailable.", projectId, "DOCUMENT_UPLOAD");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    try { storage.delete(key); }
                    catch (IOException failure) {
                        // The private orphan needs operator reconciliation; never log its path or contents.
                        LOG.warn("Rollback cleanup failed for document {}: {}", id,
                                failure.getClass().getSimpleName());
                    }
                }
            }
        });
        documents.insert(id, projectId, filename, key, bytes.length, actor);
        projects.audit(actor, projectId, "DOCUMENT_UPLOADED", id);
        return documents.active(projectId, id).orElseThrow().view();
    }

    @Transactional(readOnly = true)
    public List<DocumentView> list(UUID actor, UUID projectId) {
        projects.requireRead(actor, projectId, "DOCUMENT_LIST");
        return documents.list(projectId);
    }

    @Transactional(readOnly = true)
    public DocumentView read(UUID actor, UUID projectId, UUID id) {
        projects.requireRead(actor, projectId, "DOCUMENT_READ");
        return active(projectId, id, "DOCUMENT_READ").view();
    }

    @Transactional
    public Download download(UUID actor, UUID projectId, UUID id) {
        projects.requireRead(actor, projectId, "DOCUMENT_DOWNLOAD");
        DocumentRepository.StoredDocument document = active(projectId, id, "DOCUMENT_DOWNLOAD");
        try {
            InputStream stream = storage.open(document.key());
            try {
                projects.audit(actor, projectId, "DOCUMENT_DOWNLOADED", id);
                return new Download(document.view(), stream);
            } catch (RuntimeException failure) {
                stream.close();
                throw failure;
            }
        } catch (IOException failure) {
            throw problem(HttpStatus.SERVICE_UNAVAILABLE, "document_storage_unavailable",
                    "Document download is temporarily unavailable.", projectId, "DOCUMENT_DOWNLOAD");
        }
    }

    @Transactional
    public void requestDeletion(UUID actor, UUID projectId, UUID id) {
        projects.requireDelete(actor, projectId);
        if (!documents.markDeletionPending(projectId, id)) {
            throw problem(HttpStatus.NOT_FOUND, "document_not_found",
                    "Document not found.", projectId, "DOCUMENT_DELETE");
        }
        projects.audit(actor, projectId, "DOCUMENT_DELETE_REQUESTED", id);
    }

    private DocumentRepository.StoredDocument active(UUID project, UUID id, String action) {
        return documents.active(project, id).orElseThrow(() -> problem(HttpStatus.NOT_FOUND,
                "document_not_found", "Document not found.", project, action));
    }

    private String filename(String supplied, UUID project) {
        if (supplied == null || supplied.isBlank() || supplied.length() > 255
                || supplied.contains("/") || supplied.contains("\\")
                || supplied.chars().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)
                || !supplied.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw problem(HttpStatus.BAD_REQUEST, "invalid_filename", "Choose a PDF with a safe filename.",
                    project, "DOCUMENT_UPLOAD");
        }
        return supplied.trim();
    }

    private byte[] boundedRead(InputStream input, long maximum, UUID project) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (output.size() + (long) read > maximum) throw tooLarge(project);
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private void validatePdf(byte[] bytes, UUID project) {
        if (bytes.length < 8 || !new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw malformed(project);
        }
        try (PDDocument parsed = Loader.loadPDF(bytes)) {
            if (parsed.isEncrypted() || parsed.getNumberOfPages() < 1) throw malformed(project);
        } catch (IOException failure) {
            throw malformed(project);
        }
    }

    private DocumentProblem malformed(UUID project) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid_pdf",
                "The PDF is invalid or encrypted.", project, "DOCUMENT_UPLOAD");
    }

    private DocumentProblem tooLarge(UUID project) {
        return problem(HttpStatus.PAYLOAD_TOO_LARGE, "document_too_large",
                "The PDF exceeds the configured upload limit.", project, "DOCUMENT_UPLOAD");
    }

    private DocumentProblem problem(HttpStatus status, String code, String message, UUID project, String action) {
        return new DocumentProblem(status, code, message, project, action);
    }

    public record Download(DocumentView document, InputStream stream) { }
}
