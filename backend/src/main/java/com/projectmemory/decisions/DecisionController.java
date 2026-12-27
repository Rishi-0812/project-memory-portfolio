package com.projectmemory.decisions;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.projectmemory.auth.AuthenticatedUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects/{projectId}")
class DecisionController {
    private final DecisionService decisions;

    DecisionController(DecisionService decisions) { this.decisions = decisions; }

    @PostMapping("/documents/{documentId}/decision-scan")
    ResponseEntity<DecisionDtos.Scan> scanDocument(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID documentId) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(decisions.requestScan(user.id(), projectId, documentId));
    }

    @GetMapping("/decision-scans")
    ResponseEntity<List<DecisionDtos.Scan>> scans(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(decisions.scans(user.id(), projectId));
    }

    @GetMapping("/decision-scans/{jobId}")
    ResponseEntity<DecisionDtos.Scan> scan(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID jobId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(decisions.scan(user.id(), projectId, jobId));
    }

    @PostMapping("/decision-scans/{jobId}/retry")
    ResponseEntity<DecisionDtos.Scan> retry(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID jobId) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(decisions.retry(user.id(), projectId, jobId));
    }

    @GetMapping("/decision-suggestions")
    ResponseEntity<List<DecisionDtos.Suggestion>> suggestions(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(decisions.suggestions(user.id(), projectId));
    }

    @PostMapping("/decision-suggestions/{suggestionId}/approve")
    ResponseEntity<Created> approve(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID suggestionId,
            @RequestBody DecisionDtos.Review review) {
        UUID id = decisions.approve(user.id(), projectId, suggestionId, review);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/decisions/" + id))
                .cacheControl(CacheControl.noStore()).body(new Created(id));
    }

    @PostMapping("/decision-suggestions/{suggestionId}/reject")
    ResponseEntity<Void> reject(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID suggestionId,
            @RequestBody DecisionDtos.Review review) {
        decisions.reject(user.id(), projectId, suggestionId, review);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/decisions")
    ResponseEntity<List<DecisionDtos.Decision>> list(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(decisions.decisions(user.id(), projectId));
    }

    @PostMapping("/decisions")
    ResponseEntity<Created> manual(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @RequestBody DecisionDtos.Create request) {
        UUID id = decisions.manual(user.id(), projectId, request);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/decisions/" + id))
                .cacheControl(CacheControl.noStore()).body(new Created(id));
    }

    @PostMapping("/decisions/{decisionId}/supersede")
    ResponseEntity<Created> supersede(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID decisionId,
            @RequestBody DecisionDtos.Supersede request) {
        UUID id = decisions.supersede(user.id(), projectId, decisionId, request);
        return ResponseEntity.created(URI.create("/api/projects/" + projectId + "/decisions/" + id))
                .cacheControl(CacheControl.noStore()).body(new Created(id));
    }

    record Created(UUID id) { }
}
