package com.projectmemory.projects;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectAudit {
    private final ProjectScope scope;
    private final ProjectRepository projects;

    ProjectAudit(ProjectScope scope, ProjectRepository projects) {
        this.scope = scope;
        this.projects = projects;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void denied(UUID actor, UUID projectId, String action) {
        scope.activate(actor, projectId);
        projects.audit(actor, projectId, action, null, "DENIED");
    }
}
