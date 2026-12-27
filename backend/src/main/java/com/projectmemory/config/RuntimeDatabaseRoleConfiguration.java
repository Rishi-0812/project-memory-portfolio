package com.projectmemory.config;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.regex.Pattern;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Flyway uses the existing migration login. The pooled application DataSource
 * uses a different login that does not own tables or bypass row security.
 */
@Configuration
public class RuntimeDatabaseRoleConfiguration {

    private static final Pattern LOCAL_SECRET = Pattern.compile("[A-Za-z0-9_-]{24,}");

    @Bean
    FlywayMigrationStrategy migrationStrategy(
            @Value("${project-memory.database.runtime-password}") String runtimePassword,
            @Value("${project-memory.database.worker-password}") String workerPassword,
            @Value("${spring.flyway.password}") String migrationPassword) {
        if (!LOCAL_SECRET.matcher(runtimePassword).matches()) {
            throw new IllegalStateException("Set a unique runtime database password of at least 24 URL-safe characters.");
        }
        if (!LOCAL_SECRET.matcher(workerPassword).matches()) {
            throw new IllegalStateException("Set a unique worker database password of at least 24 URL-safe characters.");
        }
        if (runtimePassword.equals(migrationPassword) || workerPassword.equals(migrationPassword)
                || workerPassword.equals(runtimePassword)) {
            throw new IllegalStateException("The migration, runtime, and worker database passwords must differ.");
        }
        return flyway -> {
            provisionRole(flyway, "project_memory_runtime", runtimePassword);
            provisionRole(flyway, "project_memory_worker", workerPassword);
            flyway.migrate();
        };
    }

    private void provisionRole(Flyway flyway, String role, String password) {
        try (Connection connection = flyway.getConfiguration().getDataSource().getConnection();
                Statement statement = connection.createStatement();
                ResultSet roles = statement.executeQuery(
                        "SELECT r.rolsuper, r.rolbypassrls, r.rolcanlogin, r.rolinherit, "
                                + "r.rolcreatedb, r.rolcreaterole, r.rolreplication, "
                                + "EXISTS (SELECT 1 FROM pg_auth_members a WHERE a.member = r.oid), "
                                + "EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                                + "WHERE c.relowner = r.oid AND n.nspname = 'project_memory') "
                                + "FROM pg_roles r WHERE r.rolname = '" + role + "'")) {
            if (roles.next()) {
                if (roles.getBoolean(1) || roles.getBoolean(2) || !roles.getBoolean(3)
                        || roles.getBoolean(4) || roles.getBoolean(5) || roles.getBoolean(6)
                        || roles.getBoolean(7) || roles.getBoolean(8) || roles.getBoolean(9)) {
                    throw new IllegalStateException("A limited database role has unsafe privileges.");
                }
                return;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not inspect a limited database role.");
        }
        // The secret is restricted to URL-safe characters above and never logged.
        try (Connection connection = flyway.getConfiguration().getDataSource().getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE " + role + " LOGIN NOSUPERUSER NOBYPASSRLS NOINHERIT PASSWORD '"
                    + password + "'");
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not provision a limited database role.");
        }
    }
}
