package com.projectmemory.projects;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.time.Instant;
import java.time.Duration;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {
    private static final UUID NO_PROJECT = new UUID(0, 0);

    private final ProjectRepository projects;
    private final ProjectScope scope;
    private final RecentAuthentication recentAuthentication;

    ProjectService(ProjectRepository projects, ProjectScope scope, RecentAuthentication recentAuthentication) {
        this.projects = projects;
        this.scope = scope;
        this.recentAuthentication = recentAuthentication;
    }

    @Transactional
    ProjectView create(UUID actor, ProjectInput input) {
        UUID id = UUID.randomUUID();
        scope.activate(actor, id);
        projects.lockActor(actor);
        limit(id, "PROJECT_CREATED", "PROJECT_CREATED", 10);
        projects.insert(id, input.name().trim(), description(input.description()), actor);
        if (!projects.addMember(id, actor, ProjectRole.OWNER)) {
            throw new IllegalStateException("Initial owner membership was not created.");
        }
        projects.audit(actor, id, "PROJECT_CREATED", id, "SUCCESS");
        return projects.find(id).orElseThrow();
    }

    @Transactional(readOnly = true)
    List<ProjectView> list(UUID actor) {
        scope.activate(actor, NO_PROJECT);
        List<UUID> ids = projects.myProjectIds();
        List<ProjectView> result = new ArrayList<>();
        for (UUID id : ids) {
            scope.activate(actor, id);
            projects.find(id).ifPresent(result::add);
        }
        return result;
    }

    @Transactional(readOnly = true)
    ProjectView read(UUID actor, UUID projectId) {
        scope.activate(actor, projectId);
        return projects.find(projectId).orElseThrow(() -> missing(projectId, "PROJECT_READ"));
    }

    @Transactional
    ProjectView update(UUID actor, UUID projectId, ProjectInput input) {
        scope.activate(actor, projectId);
        requireOwner(actor, projectId, "PROJECT_UPDATED");
        lockForOwner(actor, projectId, "PROJECT_UPDATED");
        if (!projects.update(projectId, input.name().trim(), description(input.description()))) {
            throw missing(projectId, "PROJECT_UPDATED");
        }
        projects.audit(actor, projectId, "PROJECT_UPDATED", projectId, "SUCCESS");
        return projects.find(projectId).orElseThrow();
    }

    @Transactional(readOnly = true)
    List<MemberView> members(UUID actor, UUID projectId) {
        scope.activate(actor, projectId);
        requireMember(actor, projectId, "MEMBERS_READ");
        return projects.members(projectId);
    }

    @Transactional
    MemberView addMember(UUID actor, UUID projectId, MemberInput input) {
        scope.activate(actor, projectId);
        requireOwner(actor, projectId, "MEMBER_ADDED");
        recentAuthentication.require(projectId, "MEMBER_ADDED");
        projects.lockActor(actor);
        limit(projectId, "MEMBER_", "MEMBER_ADDED", 30);
        lockForOwner(actor, projectId, "MEMBER_ADDED");
        UUID userId = projects.verifiedUserId(input.email().trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ProjectProblem(HttpStatus.NOT_FOUND, "eligible_user_not_found",
                        "An eligible verified account was not found.", projectId, "MEMBER_ADDED"));
        if (!projects.addMember(projectId, userId, input.role())) {
            throw new ProjectProblem(HttpStatus.CONFLICT, "membership_exists",
                    "This account is already a member.", projectId, "MEMBER_ADDED");
        }
        projects.audit(actor, projectId, "MEMBER_ADDED", userId, "SUCCESS");
        return projects.members(projectId).stream().filter(member -> member.userId().equals(userId))
                .findFirst().orElseThrow();
    }

    @Transactional
    MemberView changeRole(UUID actor, UUID projectId, UUID userId, RoleInput input) {
        scope.activate(actor, projectId);
        requireOwner(actor, projectId, "MEMBER_ROLE_CHANGED");
        recentAuthentication.require(projectId, "MEMBER_ROLE_CHANGED");
        projects.lockActor(actor);
        limit(projectId, "MEMBER_", "MEMBER_ROLE_CHANGED", 30);
        lockForOwner(actor, projectId, "MEMBER_ROLE_CHANGED");
        ProjectRole oldRole = projects.memberRole(projectId, userId)
                .orElseThrow(() -> missing(projectId, "MEMBER_ROLE_CHANGED"));
        protectLastOwner(projectId, oldRole, input.role());
        if (!projects.changeRole(projectId, userId, input.role())) {
            throw missing(projectId, "MEMBER_ROLE_CHANGED");
        }
        projects.audit(actor, projectId, "MEMBER_ROLE_CHANGED", userId, "SUCCESS");
        return projects.members(projectId).stream().filter(member -> member.userId().equals(userId))
                .findFirst().orElseThrow();
    }

    @Transactional
    void removeMember(UUID actor, UUID projectId, UUID userId) {
        scope.activate(actor, projectId);
        requireOwner(actor, projectId, "MEMBER_REMOVED");
        recentAuthentication.require(projectId, "MEMBER_REMOVED");
        projects.lockActor(actor);
        limit(projectId, "MEMBER_", "MEMBER_REMOVED", 30);
        lockForOwner(actor, projectId, "MEMBER_REMOVED");
        ProjectRole oldRole = projects.memberRole(projectId, userId)
                .orElseThrow(() -> missing(projectId, "MEMBER_REMOVED"));
        protectLastOwner(projectId, oldRole, null);
        if (!projects.remove(projectId, userId)) {
            throw missing(projectId, "MEMBER_REMOVED");
        }
        projects.audit(actor, projectId, "MEMBER_REMOVED", userId, "SUCCESS");
    }

    private void requireMember(UUID actor, UUID projectId, String action) {
        if (projects.role(projectId, actor).isEmpty()) {
            throw missing(projectId, action);
        }
    }

    private void requireOwner(UUID actor, UUID projectId, String action) {
        ProjectRole role = projects.role(projectId, actor).orElseThrow(() -> missing(projectId, action));
        if (role != ProjectRole.OWNER) {
            throw new ProjectProblem(HttpStatus.FORBIDDEN, "owner_required",
                    "Only a project owner can make this change.", projectId, action);
        }
    }

    private void lockForOwner(UUID actor, UUID projectId, String action) {
        if (!projects.lockProject(projectId)) {
            requireOwner(actor, projectId, action);
            throw missing(projectId, action);
        }
        requireOwner(actor, projectId, action);
    }

    private void protectLastOwner(UUID projectId, ProjectRole oldRole, ProjectRole newRole) {
        if (oldRole == ProjectRole.OWNER && newRole != ProjectRole.OWNER && projects.owners(projectId) <= 1) {
            throw new ProjectProblem(HttpStatus.CONFLICT, "last_owner",
                    "A project must keep at least one owner.", projectId, "LAST_OWNER_CHANGE");
        }
    }

    private String description(String value) { return value == null ? "" : value.trim(); }

    private void limit(UUID projectId, String prefix, String action, int maximum) {
        if (projects.recentActions(prefix, Instant.now().minus(Duration.ofHours(1))) >= maximum) {
            throw new ProjectProblem(HttpStatus.TOO_MANY_REQUESTS, "project_rate_limited",
                    "Too many project changes. Try again later.", projectId, action);
        }
    }

    private ProjectProblem missing(UUID projectId, String action) {
        return new ProjectProblem(HttpStatus.NOT_FOUND, "project_not_found",
                "Project or member not found.", projectId, action);
    }
}
