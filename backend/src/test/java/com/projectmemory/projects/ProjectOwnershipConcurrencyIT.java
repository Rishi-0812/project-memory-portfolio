package com.projectmemory.projects;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class ProjectOwnershipConcurrencyIT {
    @Container static PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:0.8.7-pg17-trixie")
                    .asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "project_memory_runtime");
        registry.add("spring.datasource.password", () -> "test-runtime-password-for-containers-12345");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("project-memory.database.runtime-password", () -> "test-runtime-password-for-containers-12345");
        registry.add("project-memory.database.worker-password", () -> "test-worker-password-for-containers-12345");
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean VerificationEmailSender emailSender;

    @Test
    void simultaneousDemotionsCannotLeaveTheProjectWithoutAnOwner() throws Exception {
        UUID first = user(); UUID second = user();
        String response = mvc.perform(post("/api/projects").with(actor(first)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Concurrent project\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID project = UUID.fromString(JsonPath.read(response, "$.id"));
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(first)).with(csrf())
                        .session(recentSession()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + second + "@example.test\",\"role\":\"OWNER\"}"))
                .andExpect(status().isCreated());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var a = CompletableFuture.supplyAsync(() -> demote(first, second, project, ready, start));
        var b = CompletableFuture.supplyAsync(() -> demote(second, first, project, ready, start));
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        List<Integer> statuses = List.of(a.join(), b.join());
        assertThat(statuses).contains(200);
        assertThat(statuses).allMatch(code -> code == 200 || code == 403 || code == 409);

        Integer owners = new TransactionTemplate(transactions).execute(status -> {
            jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class,
                    first.toString());
            jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class,
                    project.toString());
            return jdbc.queryForObject("SELECT count(*) FROM project_memory.project_memberships "
                    + "WHERE project_id = ? AND role = 'OWNER'", Integer.class, project);
        });
        assertThat(owners).isEqualTo(1);
    }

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

    private int demote(UUID actor, UUID target, UUID project, CountDownLatch ready, CountDownLatch start) {
        try {
            ready.countDown();
            if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("Requests did not start together.");
            return mvc.perform(patch("/api/projects/{id}/members/{user}", project, target)
                            .with(actor(actor)).with(csrf()).session(recentSession())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"MEMBER\"}"))
                    .andReturn().getResponse().getStatus();
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }
}
