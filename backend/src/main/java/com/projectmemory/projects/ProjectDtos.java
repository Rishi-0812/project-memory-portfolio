package com.projectmemory.projects;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Email;

record ProjectInput(@NotBlank @Size(max = 120) String name,
        @Size(max = 1000) String description) {
}

record MemberInput(@NotBlank @Email String email, @NotNull ProjectRole role) {
}

record RoleInput(@NotNull ProjectRole role) {
}

record ProjectView(UUID id, String name, String description, ProjectRole role,
        Instant createdAt, Instant updatedAt) {
}

record MemberView(UUID userId, String email, ProjectRole role, Instant joinedAt) {
}
