package com.projectmemory.decisions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;
import com.projectmemory.auth.AuthenticatedUser;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class DecisionIT {
    private static final String WORKER_PASSWORD = "test-worker-password-for-containers-12345";
    @Container static PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:0.8.7-pg17-trixie")
                    .asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "project_memory_runtime");
        registry.add("spring.datasource.password", () -> "test-runtime-password-for-containers-12345");
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("project-memory.database.runtime-password", () -> "test-runtime-password-for-containers-12345");
        registry.add("project-memory.database.worker-password", () -> WORKER_PASSWORD);
        registry.add("project-memory.documents.processing.initial-delay-ms", () -> "600000");
        registry.add("project-memory.embeddings.initial-delay-ms", () -> "600000");
        registry.add("project-memory.decisions.initial-delay-ms", () -> "600000");
    }

    @Autowired MockMvc mvc;
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate runtime;
    @Autowired DecisionJobRepository jobs;
    @Autowired DecisionDetectionWorker worker;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean DecisionExtractionProvider extractor;
    private JdbcTemplate admin;

    @BeforeEach void setup() {
        admin = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        admin.update("UPDATE project_memory.decision_detection_jobs SET status='CANCELLED', "
                + "lease_token=NULL,lease_until=NULL WHERE status IN ('PENDING','PROCESSING')");
        when(extractor.profile()).thenReturn("fictional-decision-v1");
    }

    private UUID user() {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.users(id,email,password_hash,email_verified) "
                + "VALUES (?,?,'test-hash',TRUE)", id, id + "@example.test");
        return id;
    }

    private UUID project(UUID owner) {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.projects(id,name,created_by) VALUES (?,'Fictional',?)", id, owner);
        member(id, owner, "OWNER");
        return id;
    }

    private void member(UUID project, UUID actor, String role) {
        admin.update("INSERT INTO project_memory.project_memberships(project_id,user_id,role) VALUES (?,?,?)",
                project, actor, role);
    }

    private Source source(UUID actor, UUID project) {
        UUID document = UUID.randomUUID();
        UUID chunk = UUID.randomUUID();
        String text = "The team decided to exclude payments from the MVP.";
        admin.update("INSERT INTO project_memory.documents "
                + "(id,project_id,original_filename,storage_key,size_bytes,uploaded_by) "
                + "VALUES (?,?,'fictional.pdf',?,100,?)", document, project,
                UUID.randomUUID().toString().replace("-", "") + ".pdf", actor);
        admin.update("INSERT INTO project_memory.document_processing_jobs(document_id,project_id) VALUES (?,?)",
                document, project);
        admin.update("INSERT INTO project_memory.document_chunks "
                + "(id,document_id,project_id,ordinal,page_number,start_offset,end_offset,content) "
                + "VALUES (?,?,?,0,1,0,?,?)", chunk, document, project, text.length(), text);
        admin.update("UPDATE project_memory.document_processing_jobs SET status='READY', "
                + "processed_at=CURRENT_TIMESTAMP WHERE document_id=?", document);
        return new Source(document, chunk);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor actor(UUID id) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(id, id + "@example.test", true), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private MockHttpSession recent() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("projectMemoryAuthenticatedAt", Instant.now());
        return session;
    }

    private UUID scan(UUID owner, UUID project, UUID document) throws Exception {
        String body = mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan", project, document)
                .with(actor(owner)).with(csrf())).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    private UUID candidate(UUID owner, UUID project, Source source) throws Exception {
        when(extractor.extract(anyList())).thenAnswer(call -> {
            List<DecisionJobRepository.Chunk> chunks = call.getArgument(0);
            return List.of(new DecisionCandidate("Exclude payments", "Exclude payments from the MVP.",
                    "DECISION", "a".repeat(64), List.of(new DecisionCandidate.Source(
                    chunks.getFirst().id(), chunks.getFirst().pageNumber(), "decided to exclude payments"))));
        });
        scan(owner, project, source.document());
        worker.process(jobs.claim().orElseThrow());
        String body = mvc.perform(get("/api/projects/{p}/decision-suggestions", project)
                .with(actor(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$[0].id"));
    }

    @Test void scanLimitDoesNotAdvertiseTheManualRetryCooldown() throws Exception {
        UUID owner = user(), project = project(owner);
        Source source = source(owner, project);
        for (int request = 0; request < 5; request++) {
            mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan", project, source.document())
                    .with(actor(owner)).with(csrf())).andExpect(status().isAccepted());
        }
        String retryAfter = mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan",
                project, source.document()).with(actor(owner)).with(csrf()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("decision_scan_rate_limited"))
                .andReturn().getResponse().getHeader("Retry-After");
        assertThat(retryAfter).isNull();
    }

    @Test void scanReviewRolesAndSourceDeletionAreEnforced() throws Exception {
        UUID owner = user(), viewer = user(), outsider = user();
        UUID project = project(owner); member(project, viewer, "VIEWER");
        Source source = source(owner, project);
        mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan", project, source.document())
                .with(actor(viewer)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan", project, source.document())
                .with(actor(outsider)).with(csrf())).andExpect(status().isNotFound());
        UUID suggestion = candidate(owner, project, source);
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/approve", project, suggestion)
                .with(actor(viewer)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/approve", project, suggestion)
                .with(actor(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("reauth_required"));
        String approved = mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/approve", project, suggestion)
                .with(actor(owner)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID decision = UUID.fromString(JsonPath.read(approved, "$.id"));
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/approve", project, suggestion)
                .with(actor(owner)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/projects/{p}/decisions", project).with(actor(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(decision.toString()));
        mvc.perform(get("/api/projects/{p}/decisions", project).with(actor(outsider)))
                .andExpect(status().isNotFound());

        admin.update("UPDATE project_memory.documents SET status='DELETION_PENDING', "
                + "deletion_requested_at=CURRENT_TIMESTAMP WHERE id=?", source.document());
        assertThat(admin.queryForObject("SELECT quote FROM project_memory.decision_evidence "
                + "WHERE decision_id=?", String.class, decision)).isNull();
        assertThat(admin.queryForObject("SELECT title FROM project_memory.decision_suggestions "
                + "WHERE id=?", String.class, suggestion)).isEqualTo("Source unavailable");
        mvc.perform(get("/api/projects/{p}/decisions", project).with(actor(viewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].evidence[0].sourceState").value("UNAVAILABLE"));
    }

    @Test void manualSupersessionAndDirectRlsStayWithinProject() throws Exception {
        UUID owner = user(), outsider = user(), viewer = user();
        UUID project = project(owner), other = project(outsider);
        member(project, viewer, "VIEWER");
        String body = mvc.perform(post("/api/projects/{p}/decisions", project).with(actor(owner))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Use blue\",\"statement\":\"Use blue for the fictional UI.\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID first = UUID.fromString(JsonPath.read(body, "$.id"));
        mvc.perform(post("/api/projects/{p}/decisions/{d}/supersede", other, first)
                .with(actor(outsider)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Use green\",\"statement\":\"Use green for the fictional UI.\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/projects/{p}/decisions/{d}/supersede", project, first)
                .with(actor(owner)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Use green\",\"statement\":\"Use green for the fictional UI.\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/projects/{p}/decisions/{d}/supersede", project, first)
                .with(actor(owner)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Use red\",\"statement\":\"Use red for the fictional UI.\"}"))
                .andExpect(status().isConflict());
        assertThat(admin.queryForObject("SELECT status FROM project_memory.decisions WHERE id=?",
                String.class, first)).isEqualTo("SUPERSEDED");
        Integer invisible = new TransactionTemplate(transactions).execute(status -> {
            runtime.queryForObject("SELECT set_config('project_memory.actor_id',?,true)", String.class,
                    outsider.toString());
            runtime.queryForObject("SELECT set_config('project_memory.project_id',?,true)", String.class,
                    other.toString());
            return runtime.queryForObject("SELECT count(*) FROM project_memory.decisions WHERE id=?",
                    Integer.class, first);
        });
        assertThat(invisible).isZero();
        assertThatThrownBy(() -> new TransactionTemplate(transactions).execute(status -> {
            runtime.queryForObject("SELECT set_config('project_memory.actor_id',?,true)",
                    String.class, viewer.toString());
            runtime.queryForObject("SELECT set_config('project_memory.project_id',?,true)",
                    String.class, project.toString());
            runtime.update("INSERT INTO project_memory.decisions "
                    + "(id,project_id,title,statement,origin,created_by) "
                    + "VALUES (?,?,'Bypass','Viewer may not add decisions.','MANUAL',?)",
                    UUID.randomUUID(), project, viewer);
            return null;
        })).isInstanceOf(org.springframework.dao.DataAccessException.class);
        JdbcTemplate workerDb = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(),
                "project_memory_worker", WORKER_PASSWORD));
        assertThatThrownBy(() -> workerDb.queryForObject(
                "SELECT count(*) FROM project_memory.decisions", Integer.class))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test void reprocessingStalesPendingSuggestionAndScrubsItsText() throws Exception {
        UUID owner = user(), project = project(owner);
        Source source = source(owner, project);
        UUID suggestion = candidate(owner, project, source);
        admin.update("UPDATE project_memory.document_processing_jobs SET "
                + "processed_at=processed_at + INTERVAL '1 second' WHERE document_id=?", source.document());
        assertThat(admin.queryForObject("SELECT status FROM project_memory.decision_suggestions "
                + "WHERE id=?", String.class, suggestion)).isEqualTo("STALE");
        assertThat(admin.queryForObject("SELECT statement FROM project_memory.decision_suggestions "
                + "WHERE id=?", String.class, suggestion)).isEqualTo("Suggestion source was removed.");
        assertThat(admin.queryForObject("SELECT quote FROM project_memory.decision_evidence "
                + "WHERE suggestion_id=?", String.class, suggestion)).isNull();
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/approve", project, suggestion)
                .with(actor(owner)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isConflict());
    }

    @Test void expiredLeaseCannotPublishAndMalformedWorkerPayloadIsRejected() throws Exception {
        UUID owner = user(), project = project(owner);
        Source source = source(owner, project);
        scan(owner, project, source.document());
        DecisionJobRepository.Claim claim = jobs.claim().orElseThrow();
        JdbcTemplate workerDb = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(),
                "project_memory_worker", WORKER_PASSWORD));
        assertThatThrownBy(() -> workerDb.queryForObject(
                "SELECT project_memory.complete_decision_job(?,?,?::jsonb)", Boolean.class,
                claim.jobId(), claim.token(), "[{\"classification\":\"DECISION\",\"evidence\":[]}]"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.decision_suggestions "
                + "WHERE job_id=?", Integer.class, claim.jobId())).isZero();
        admin.update("UPDATE project_memory.decision_detection_jobs SET lease_until="
                + "clock_timestamp()-INTERVAL '1 second' WHERE id=?", claim.jobId());
        assertThat(jobs.complete(claim, List.of())).isFalse();
        assertThat(jobs.renew(claim)).isFalse();
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.decision_suggestions "
                + "WHERE job_id=?", Integer.class, claim.jobId())).isZero();
    }

    @Test void csrfAndProjectMembershipProtectReviewWrites() throws Exception {
        UUID owner = user(), outsider = user(), project = project(owner);
        Source source = source(owner, project);
        UUID suggestion = candidate(owner, project, source);
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/reject", project, suggestion)
                .with(actor(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/reject", project, suggestion)
                .with(actor(outsider)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0}"))
                .andExpect(status().isNotFound());
        assertThat(admin.queryForObject("SELECT status FROM project_memory.decision_suggestions "
                + "WHERE id=?", String.class, suggestion)).isEqualTo("PENDING");
    }

    @Test void revokedScanRequesterCannotPublishResults() throws Exception {
        UUID owner = user(), secondOwner = user(), project = project(owner);
        member(project, secondOwner, "OWNER");
        Source source = source(owner, project);
        scan(owner, project, source.document());
        DecisionJobRepository.Claim claim = jobs.claim().orElseThrow();
        admin.update("DELETE FROM project_memory.project_memberships "
                + "WHERE project_id=? AND user_id=?", project, owner);
        assertThat(jobs.renew(claim)).isFalse();
        assertThat(jobs.chunks(claim, -1, 8)).isEmpty();
        assertThat(jobs.complete(claim, List.of())).isFalse();
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.decision_suggestions "
                + "WHERE job_id=?", Integer.class, claim.jobId())).isZero();
    }

    @Test void concurrentReviewAllowsOnlyOneApproval() throws Exception {
        UUID owner = user(), project = project(owner);
        Source source = source(owner, project);
        UUID suggestion = candidate(owner, project, source);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> approve = () -> {
                start.await();
                return mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/approve",
                        project, suggestion).with(actor(owner)).with(csrf()).session(recent())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                        .andReturn().getResponse().getStatus();
            };
            var first = executor.submit(approve);
            var second = executor.submit(approve);
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 409);
            assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.decisions "
                    + "WHERE suggestion_id=?", Integer.class, suggestion)).isEqualTo(1);
        } finally { executor.shutdownNow(); }
    }

    @Test void deletionScrubsRejectedSuggestionAndReviewerReason() throws Exception {
        UUID owner = user(), project = project(owner);
        Source source = source(owner, project);
        UUID suggestion = candidate(owner, project, source);
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/reject", project, suggestion)
                .with(actor(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"reason\":\"Source says exclude payments\"}"))
                .andExpect(status().isNoContent());
        admin.update("UPDATE project_memory.documents SET status='DELETION_PENDING', "
                + "deletion_requested_at=CURRENT_TIMESTAMP WHERE id=?", source.document());
        assertThat(admin.queryForObject("SELECT title FROM project_memory.decision_suggestions "
                + "WHERE id=?", String.class, suggestion)).isEqualTo("Source unavailable");
        assertThat(admin.queryForObject("SELECT rejection_reason FROM project_memory.decision_suggestions "
                + "WHERE id=?", String.class, suggestion)).isNull();
    }

    record Source(UUID document, UUID chunk) { }
}
