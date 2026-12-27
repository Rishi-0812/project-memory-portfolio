package com.projectmemory.projects;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;

import com.jayway.jsonpath.JsonPath;
import com.projectmemory.auth.AuthenticatedUser;
import com.projectmemory.auth.VerificationEmailSender;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class ProjectsIT {
    private static final String TEST_PASSWORD = "test-runtime-password-for-containers-12345";

    @Container static PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:0.8.7-pg17-trixie")
                    .asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "project_memory_runtime");
        registry.add("spring.datasource.password", () -> TEST_PASSWORD);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "1");
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("project-memory.database.runtime-password", () -> TEST_PASSWORD);
        registry.add("project-memory.database.worker-password", () -> "test-worker-password-for-containers-12345");
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transactions;
    @Autowired Flyway flyway;
    @Autowired ProjectService projects;
    @MockitoBean VerificationEmailSender emailSender;

    private UUID user() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO project_memory.users (id, email, password_hash, email_verified) "
                + "VALUES (?, ?, 'test-hash', TRUE)", id, id + "@example.test");
        return id;
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor actor(UUID id) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(id, id + "@example.test", true), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private MockHttpSession recentSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("projectMemoryAuthenticatedAt", Instant.now());
        return session;
    }

    private UUID create(UUID actor) throws Exception {
        String json = mvc.perform(post("/api/projects").with(actor(actor)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  Test project  \",\"description\":\"Sample\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("OWNER"))
                .andExpect(jsonPath("$.name").value("Test project"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    @Test
    void createsOwnerAndSeparatesProjectListsAndDetails() throws Exception {
        UUID owner = user(); UUID outsider = user();
        UUID project = create(owner);
        mvc.perform(get("/api/projects").with(actor(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(project.toString()));
        mvc.perform(get("/api/projects").with(actor(outsider)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/projects/{id}", project).with(actor(outsider)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/projects/{id}", UUID.randomUUID()).with(actor(outsider)))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_memory.projects", Integer.class)).isZero();
    }

    @Test
    void enforcesRolesDuplicateMembershipAndLastOwner() throws Exception {
        UUID owner = user(); UUID member = user(); UUID viewer = user(); UUID outsider = user();
        UUID project = create(owner);
        MockHttpSession session = recentSession();
        for (var entry : List.of(new Object[] {member, "MEMBER"}, new Object[] {viewer, "VIEWER"})) {
            UUID id = (UUID) entry[0]; String role = (String) entry[1];
            mvc.perform(post("/api/projects/{id}/members", project).with(actor(owner)).with(csrf())
                            .session(session).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + id + "@example.test\",\"role\":\"" + role + "\"}"))
                    .andExpect(status().isCreated());
        }
        mvc.perform(get("/api/projects/{id}/members", project).with(actor(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        mvc.perform(patch("/api/projects/{id}", project).with(actor(member)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Denied\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/projects/{id}", project).with(actor(viewer)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Denied\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(viewer)).with(csrf())
                        .session(recentSession()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + outsider + "@example.test\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/projects/{id}", project).with(actor(outsider)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Denied\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(owner)).with(csrf())
                        .session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + member + "@example.test\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/projects/{id}/members/{user}", project, owner)
                        .with(actor(owner)).with(csrf()).session(session))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("last_owner"));
        mvc.perform(patch("/api/projects/{id}/members/{user}", project, owner)
                        .with(actor(owner)).with(csrf()).session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"VIEWER\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsMissingSessionCsrfAndStalePrimaryAuthentication() throws Exception {
        UUID owner = user(); UUID target = user(); UUID project = create(owner);
        mvc.perform(get("/api/projects/{id}", project)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"No session\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/projects").with(actor(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"No token\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + target + "@example.test\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("reauth_required"));
        MockHttpSession expired = recentSession();
        expired.setAttribute("projectMemoryAuthenticatedAt", Instant.now().minusSeconds(601));
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(owner)).with(csrf())
                        .session(expired).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + target + "@example.test\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerCanUpdateDetailsAndMembersButUnverifiedAccountsCannotJoin() throws Exception {
        UUID owner = user(); UUID teammate = user(); UUID project = create(owner);
        UUID unverified = UUID.randomUUID();
        jdbc.update("INSERT INTO project_memory.users (id, email, password_hash) VALUES (?, ?, 'test-hash')",
                unverified, unverified + "@example.test");
        mvc.perform(patch("/api/projects/{id}", project).with(actor(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Updated\",\"description\":\"Reviewed\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Updated"));
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(owner)).with(csrf())
                        .session(recentSession()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + unverified + "@example.test\",\"role\":\"MEMBER\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(owner)).with(csrf())
                        .session(recentSession()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + teammate + "@example.test\",\"role\":\"VIEWER\"}"))
                .andExpect(status().isCreated());
        mvc.perform(patch("/api/projects/{id}/members/{user}", project, teammate)
                        .with(actor(owner)).with(csrf()).session(recentSession())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"MEMBER\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MEMBER"));
        mvc.perform(delete("/api/projects/{id}/members/{user}", project, teammate)
                        .with(actor(owner)).with(csrf()).session(recentSession()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/projects/{id}", project).with(actor(teammate)))
                .andExpect(status().isNotFound());
    }

    @Test
    void databasePoliciesRejectWritesWithoutContextAndWrongActor() throws Exception {
        UUID owner = user(); UUID outsider = user(); UUID project = create(owner);
        assertThat(jdbc.update("UPDATE project_memory.projects SET name = 'Denied' WHERE id = ?", project))
                .isZero();
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        Integer changed = transaction.execute(status -> {
            context(outsider, project);
            return jdbc.update("UPDATE project_memory.projects SET name = 'Denied' WHERE id = ?", project);
        });
        assertThat(changed).isZero();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO project_memory.project_memberships "
                + "(project_id, user_id, role) VALUES (?, ?, 'OWNER')", project, outsider))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void sharedDatabaseLimitStopsExcessiveProjectCreation() throws Exception {
        UUID actor = user();
        for (int attempt = 0; attempt < 10; attempt++) create(actor);
        mvc.perform(post("/api/projects").with(actor(actor)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"One too many\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("project_rate_limited"));
    }

    @Test
    void recordsSuccessfulChangesAndDeniedPrivateReadsWithoutLeakingAuditRows() throws Exception {
        UUID owner = user(); UUID outsider = user(); UUID project = create(owner);
        mvc.perform(get("/api/projects/{id}", project).with(actor(outsider)))
                .andExpect(status().isNotFound());
        assertThatThrownBy(() -> jdbc.queryForObject(
                "SELECT count(*) FROM project_memory.project_audit_events", Integer.class))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        JdbcTemplate migrationJdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        assertThat(migrationJdbc.queryForObject("SELECT count(*) FROM project_memory.project_audit_events "
                + "WHERE actor_id = ? AND project_id = ? AND action = 'PROJECT_CREATED' AND outcome = 'SUCCESS'",
                Integer.class, owner, project)).isEqualTo(1);
        assertThat(migrationJdbc.queryForObject("SELECT count(*) FROM project_memory.project_audit_events "
                + "WHERE actor_id = ? AND project_id = ? AND action = 'PROJECT_READ' AND outcome = 'DENIED'",
                Integer.class, outsider, project)).isEqualTo(1);
    }

    @Test
    void runtimeRoleAndTransactionLocalContextEnforceRlsAcrossPoolReuse() throws Exception {
        UUID first = user(); UUID second = user();
        UUID firstProject = create(first); UUID secondProject = create(second);
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("project_memory_runtime");
        assertThat(jdbc.queryForObject("SELECT rolsuper OR rolbypassrls OR rolcreatedb OR rolcreaterole "
                + "OR rolreplication FROM pg_roles WHERE rolname = current_user",
                Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT relforcerowsecurity FROM pg_class "
                + "WHERE oid = 'project_memory.projects'::regclass", Boolean.class)).isTrue();
        Integer connection = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_memory.projects", Integer.class)).isZero();
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        Integer ownRows = transaction.execute(status -> {
            context(first, firstProject);
            return jdbc.queryForObject("SELECT count(*) FROM project_memory.projects", Integer.class);
        });
        assertThat(ownRows).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class)).isEqualTo(connection);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_memory.projects", Integer.class)).isZero();
        Integer foreignRows = transaction.execute(status -> {
            context(first, secondProject);
            return jdbc.queryForObject("SELECT count(*) FROM project_memory.projects", Integer.class);
        });
        assertThat(foreignRows).isZero();
        Integer secondRows = transaction.execute(status -> {
            context(second, secondProject);
            return jdbc.queryForObject("SELECT count(*) FROM project_memory.projects", Integer.class);
        });
        assertThat(secondRows).isEqualTo(1);
    }

    private void context(UUID actor, UUID project) {
        jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class, actor.toString());
        jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class, project.toString());
    }

}
