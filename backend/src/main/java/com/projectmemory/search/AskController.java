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
class AskController {
    private final AskService ask;

    AskController(AskService ask) { this.ask = ask; }

    @PostMapping("/ask")
    ResponseEntity<AskResponse> ask(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @RequestBody AskRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ask.ask(user.id(), projectId, request));
    }
}
