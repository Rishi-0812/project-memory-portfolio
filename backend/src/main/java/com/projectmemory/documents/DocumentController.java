package com.projectmemory.documents;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import com.projectmemory.auth.AuthenticatedUser;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/projects/{projectId}/documents")
class DocumentController {
    private final DocumentService documents;
    private final DocumentPurgeService purge;
    private final DocumentProcessingService processing;

    DocumentController(DocumentService documents, DocumentPurgeService purge, DocumentProcessingService processing) {
        this.documents = documents;
        this.purge = purge;
        this.processing = processing;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<DocumentView> upload(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @RequestPart("file") MultipartFile file) {
        DocumentView created = documents.upload(user.id(), projectId, file);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/documents/" + created.id()))
                .cacheControl(CacheControl.noStore()).body(created);
    }

    @GetMapping
    ResponseEntity<List<DocumentView>> list(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(documents.list(user.id(), projectId));
    }

    @GetMapping("/{documentId}")
    ResponseEntity<DocumentView> read(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID documentId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(documents.read(user.id(), projectId, documentId));
    }

    @GetMapping("/{documentId}/download")
    ResponseEntity<InputStreamResource> download(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID documentId) {
        DocumentService.Download result = documents.download(user.id(), projectId, documentId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(result.document().sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(result.document().originalFilename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new InputStreamResource(result.stream()));
    }

    @DeleteMapping("/{documentId}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID documentId) {
        documents.requestDeletion(user.id(), projectId, documentId);
        purge.purgeOne(documentId);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/{documentId}/processing/retry")
    ResponseEntity<DocumentView> retry(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID documentId) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(processing.retry(user.id(), projectId, documentId));
    }
}
