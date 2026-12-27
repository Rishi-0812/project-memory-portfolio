package com.projectmemory.search;

import java.util.UUID;

import com.projectmemory.auth.AuthenticatedUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects/{projectId}")
class SearchController {
    private final SearchService search;
    private final SearchAccess access;

    SearchController(SearchService search, SearchAccess access) {
        this.search = search;
        this.access = access;
    }

    @PostMapping("/search")
    ResponseEntity<SearchResponse> search(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @RequestBody SearchRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(search.search(user.id(), projectId, request));
    }

    @PostMapping("/documents/{documentId}/embeddings/retry")
    ResponseEntity<Void> retry(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID documentId) {
        access.retry(user.id(), projectId, documentId);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }
}
