package com.projectmemory.projects;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.projectmemory.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects")
class ProjectController {
    private final ProjectService projects;

    ProjectController(ProjectService projects) { this.projects = projects; }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ProjectView> create(@AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody ProjectInput input) {
        ProjectView result = projects.create(user.id(), input);
        return ResponseEntity.created(URI.create("/api/projects/" + result.id()))
                .cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping
    ResponseEntity<List<ProjectView>> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(projects.list(user.id()));
    }

    @GetMapping("/{projectId}")
    ResponseEntity<ProjectView> read(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.read(user.id(), projectId));
    }

    @PatchMapping(path = "/{projectId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ProjectView> update(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @Valid @RequestBody ProjectInput input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.update(user.id(), projectId, input));
    }

    @GetMapping("/{projectId}/members")
    ResponseEntity<List<MemberView>> members(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.members(user.id(), projectId));
    }

    @PostMapping(path = "/{projectId}/members", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<MemberView> addMember(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @Valid @RequestBody MemberInput input) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(projects.addMember(user.id(), projectId, input));
    }

    @PatchMapping(path = "/{projectId}/members/{userId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<MemberView> changeRole(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID userId, @Valid @RequestBody RoleInput input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.changeRole(user.id(), projectId, userId, input));
    }

    @DeleteMapping("/{projectId}/members/{userId}")
    ResponseEntity<Void> removeMember(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID projectId, @PathVariable UUID userId) {
        projects.removeMember(user.id(), projectId, userId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
