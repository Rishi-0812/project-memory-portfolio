package com.projectmemory.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuntimeDatabaseRoleConfigurationTest {
    private final RuntimeDatabaseRoleConfiguration configuration = new RuntimeDatabaseRoleConfiguration();

    @Test
    void rejectsShortOrUnsafeRuntimePasswords() {
        assertThatThrownBy(() -> configuration.migrationStrategy("short", "test-worker-password-1234567890", "different-migration-password"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("24 URL-safe characters");
    }

    @Test
    void rejectsAReusedMigrationPassword() {
        String password = "same-password-for-both-database-roles";
        assertThatThrownBy(() -> configuration.migrationStrategy(password, "test-worker-password-1234567890", password))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must differ");
    }
}
