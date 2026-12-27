package com.projectmemory.auth;

import java.util.UUID;

public record AuthenticatedUser(UUID id, String email, boolean verified) {
}
