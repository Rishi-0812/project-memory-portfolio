package com.projectmemory.database;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@ActiveProfiles("local")
class FlywayMigrationIT {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:0.8.7-pg17-trixie")
                    .asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "project_memory_runtime");
        registry.add("spring.datasource.password", () -> "test-runtime-password-for-containers-12345");
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("project-memory.database.runtime-password", () -> "test-runtime-password-for-containers-12345");
        registry.add("project-memory.database.worker-password", () -> "test-worker-password-for-containers-12345");
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void flywayCreatesApplicationSchemaAndRecordsMigration() {
        Integer schemaCount = jdbc.queryForObject(
                "select count(*) from pg_namespace where nspname = 'project_memory'", Integer.class);
        Integer migrationCount = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '1' and success", Integer.class);

        assertThat(schemaCount).isEqualTo(1);
        assertThat(migrationCount).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history "
                + "where version in ('8', '9', '10', '11') and success", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from pg_tables where schemaname = 'project_memory' "
                + "and tablename in ('document_processing_jobs', 'document_chunks')", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from pg_extension where extname = 'vector'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from pg_tables where schemaname = 'project_memory' "
                + "and tablename in ('document_embedding_jobs', 'chunk_embeddings')", Integer.class)).isEqualTo(2);
    }
}
