package com.projectmemory.projects;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
class RecentAuthentication {
    private final HttpServletRequest request;

    RecentAuthentication(HttpServletRequest request) { this.request = request; }

    void require(UUID projectId, String action) {
        HttpSession session = request.getSession(false);
        Object authenticatedAt = session == null ? null : session.getAttribute("projectMemoryAuthenticatedAt");
        if (!(authenticatedAt instanceof Instant time) || time.isAfter(Instant.now())
                || Duration.between(time, Instant.now()).compareTo(Duration.ofMinutes(10)) > 0) {
            throw new ProjectProblem(HttpStatus.FORBIDDEN, "reauth_required",
                    "Sign in again before this change.", projectId, action);
        }
    }
}
