package com.projectmemory.search;

import java.util.List;
import java.util.UUID;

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
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class SemanticSearchIT {
    private static final String WORKER_PASSWORD = "test-worker-password-for-containers-12345";
    private static final String DIGEST = "sha256:" + "a".repeat(64);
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
    }

    @Autowired MockMvc mvc;
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate runtime;
    @Autowired EmbeddingJobRepository jobs;
    @Autowired EmbeddingWorker worker;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean EmbeddingProvider provider;
    @MockitoBean GenerationProvider generator;
    private JdbcTemplate admin;

    @BeforeEach
    void setup() {
        admin = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        admin.update("UPDATE project_memory.embedding_profiles SET model_digest=NULL WHERE active");
        admin.update("UPDATE project_memory.document_embedding_jobs SET status = 'CANCELLED', "
                + "lease_token = NULL, lease_until = NULL WHERE status IN ('PENDING', 'PROCESSING')");
        when(provider.embed(anyList())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return new EmbeddingProvider.EmbeddingBatch(DIGEST, texts.stream().map(this::vector).toList());
        });
    }

    private float[] vector(String text) {
        float[] values = new float[1024];
        values[text.toLowerCase().contains("release") ? 0 : 1] = 1;
        return values;
    }

    private UUID user() {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.users(id,email,password_hash,email_verified) "
                + "VALUES (?,?,'test-hash',TRUE)", id, id + "@example.test");
        return id;
    }

    private UUID project(UUID owner) {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.projects(id,name,created_by) VALUES (?,'Fictional',?)",
                id, owner);
        admin.update("INSERT INTO project_memory.project_memberships(project_id,user_id,role) "
                + "VALUES (?,?,'OWNER')", id, owner);
        return id;
    }

    private UUID document(UUID owner, UUID project, String content) {
        UUID id = UUID.randomUUID();
        String key = UUID.randomUUID().toString().replace("-", "") + ".pdf";
        admin.update("INSERT INTO project_memory.documents "
                + "(id,project_id,original_filename,storage_key,size_bytes,uploaded_by) "
                + "VALUES (?,?,'fictional.pdf',?,100,?)", id, project, key, owner);
        admin.update("INSERT INTO project_memory.document_processing_jobs(document_id,project_id) VALUES (?,?)",
                id, project);
        admin.update("INSERT INTO project_memory.document_chunks "
                + "(id,document_id,project_id,ordinal,page_number,start_offset,end_offset,content) "
                + "VALUES (?,?,?,0,2,0,?,?)", UUID.randomUUID(), id, project, content.length(), content);
        admin.update("UPDATE project_memory.document_processing_jobs SET status='READY' WHERE document_id=?", id);
        return id;
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor actor(UUID id) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(id, id + "@example.test", true), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @Test
    void indexesChunksAndReturnsProjectScopedPageCitationsInSimilarityOrder() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        UUID release = document(owner, project, "Release plan confirms Friday.");
        document(owner, project, "Architecture review confirms modules.");
        worker.process(jobs.claim().orElseThrow());
        worker.process(jobs.claim().orElseThrow());
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("READY"))
                .andExpect(jsonPath("$.hits[0].documentId").value(release.toString()))
                .andExpect(jsonPath("$.hits[0].pageNumber").value(2))
                .andExpect(jsonPath("$.hits[0].snippet").value("Release plan confirms Friday."));
    }

    @Test
    void outsiderCannotReachModelAndViewerCanSearchButCannotRetry() throws Exception {
        UUID owner = user(); UUID viewer = user(); UUID outsider = user(); UUID project = project(owner);
        admin.update("INSERT INTO project_memory.project_memberships(project_id,user_id,role) "
                + "VALUES (?,?,'VIEWER')", project, viewer);
        UUID id = document(owner, project, "Release plan confirms Friday.");
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(outsider)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(provider);
        worker.process(jobs.claim().orElseThrow());
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(viewer)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hits.length()").value(1));
        mvc.perform(post("/api/projects/{project}/documents/{id}/embeddings/retry", project, id)
                .with(actor(viewer)).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    void searchLimitRejectsTheThirtyFirstRequestBeforeCallingTheModel() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        for (int index = 0; index < 30; index++) {
            mvc.perform(post("/api/projects/{project}/search", project).with(actor(owner)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"fictional plan\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"fictional plan\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "600"))
                .andExpect(jsonPath("$.code").value("search_rate_limited"));
        verify(provider, times(30)).embed(anyList());
    }

    @Test
    void rlsAndRestrictedWorkerPrivilegesBlockCrossProjectRows() {
        UUID owner = user(); UUID outsider = user(); UUID project = project(owner);
        document(owner, project, "Release plan confirms Friday.");
        worker.process(jobs.claim().orElseThrow());
        Integer ownerCount = visible(owner, project);
        Integer outsiderCount = visible(outsider, project);
        assertThat(ownerCount).isEqualTo(1);
        assertThat(outsiderCount).isZero();
        assertThat(admin.queryForObject("SELECT has_table_privilege('project_memory_worker', "
                + "'project_memory.chunk_embeddings', 'SELECT')", Boolean.class)).isFalse();
        assertThat(admin.queryForObject("SELECT has_table_privilege('project_memory_worker', "
                + "'project_memory.document_chunks', 'SELECT')", Boolean.class)).isFalse();
    }

    private Integer visible(UUID actor, UUID project) {
        return new TransactionTemplate(transactions).execute(tx -> {
            runtime.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)",
                    String.class, actor.toString());
            runtime.queryForObject("SELECT set_config('project_memory.project_id', ?, true)",
                    String.class, project.toString());
            return runtime.queryForObject("SELECT count(*) FROM project_memory.chunk_embeddings",
                    Integer.class);
        });
    }

    @Test
    void deletionCancelsClaimAndRemovesVectorsBeforeSearch() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        UUID id = document(owner, project, "Release plan confirms Friday.");
        var claim = jobs.claim().orElseThrow();
        admin.update("UPDATE project_memory.documents SET status='DELETION_PENDING', "
                + "deletion_requested_at=CURRENT_TIMESTAMP WHERE id=?", id);
        assertThat(jobs.bindDigest(claim, DIGEST)).isFalse();
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.chunk_embeddings "
                + "WHERE document_id=?", Integer.class, id)).isZero();
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hits.length()").value(0));
    }

    @Test
    void searchNeverReturnsAnotherProjectsChunksAndDeletionHidesCompletedVectors() throws Exception {
        UUID owner = user(); UUID otherOwner = user();
        UUID first = project(owner); UUID second = project(otherOwner);
        UUID visible = document(owner, first, "Release plan in first project.");
        document(otherOwner, second, "Release plan in second project.");
        worker.process(jobs.claim().orElseThrow());
        worker.process(jobs.claim().orElseThrow());
        mvc.perform(post("/api/projects/{project}/search", first).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hits.length()").value(1))
                .andExpect(jsonPath("$.hits[0].documentId").value(visible.toString()));
        admin.update("UPDATE project_memory.documents SET status='DELETION_PENDING', "
                + "deletion_requested_at=CURRENT_TIMESTAMP WHERE id=?", visible);
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.chunk_embeddings "
                + "WHERE document_id=?", Integer.class, visible)).isZero();
        mvc.perform(post("/api/projects/{project}/search", first).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hits.length()").value(0));
    }

    @Test
    void staleLeaseCannotBindOrPublishAndNewClaimUsesAnotherToken() {
        UUID owner = user(); UUID project = project(owner);
        UUID id = document(owner, project, "Release plan confirms Friday.");
        var stale = jobs.claim().orElseThrow();
        admin.update("UPDATE project_memory.document_embedding_jobs "
                + "SET lease_until=CURRENT_TIMESTAMP-INTERVAL '1 second' WHERE document_id=?", id);
        var next = jobs.claim().orElseThrow();
        assertThat(next.leaseToken()).isNotEqualTo(stale.leaseToken());
        assertThat(jobs.bindDigest(stale, DIGEST)).isFalse();
        assertThat(jobs.write(stale, jobs.chunks(next, -1), List.of(vector("Release")))).isFalse();
        worker.process(next);
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_embedding_jobs "
                + "WHERE document_id=?", String.class, id)).isEqualTo("READY");
    }

    @Test
    void wrongModelDigestAndMissingCsrfFailWithoutExposingResults() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        document(owner, project, "Release plan confirms Friday.");
        worker.process(jobs.claim().orElseThrow());
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isForbidden());
        admin.update("UPDATE project_memory.embedding_profiles SET model_digest=? WHERE active",
                "sha256:" + "b".repeat(64));
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"release plan\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("embedding_model_mismatch"));
    }

    @Test
    void invalidQueryDoesNotCallProviderAndOwnerCanRetryFailedJobAfterCooldown() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        UUID id = document(owner, project, "Release plan confirms Friday.");
        mvc.perform(post("/api/projects/{project}/search", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"  \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(provider);
        var claim = jobs.claim().orElseThrow();
        assertThat(jobs.fail(claim, new EmbeddingFailure("INVALID_RESPONSE", false))).isTrue();
        admin.update("UPDATE project_memory.document_embedding_jobs "
                + "SET processed_at=CURRENT_TIMESTAMP-INTERVAL '6 minutes' WHERE document_id=?", id);
        mvc.perform(post("/api/projects/{project}/documents/{id}/embeddings/retry", project, id)
                .with(actor(owner)).with(csrf())).andExpect(status().isAccepted());
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_embedding_jobs "
                + "WHERE document_id=?", String.class, id)).isEqualTo("PENDING");
    }

    private String answer(String label, String quote) {
        return "{\"status\":\"ANSWERED\",\"segments\":[{\"text\":\"The fictional release is Friday.\","
                + "\"evidence\":[{\"label\":\"" + label + "\",\"quote\":\"" + quote + "\"}]}]}";
    }

    @Test
    void askReturnsCitedAnswerForViewerAndRefusesOutsiderBeforeEitherModel() throws Exception {
        UUID owner = user(); UUID viewer = user(); UUID outsider = user(); UUID project = project(owner);
        admin.update("INSERT INTO project_memory.project_memberships(project_id,user_id,role) "
                + "VALUES (?,?,'VIEWER')", project, viewer);
        UUID id = document(owner, project, "The fictional release is Friday after testing.");
        worker.process(jobs.claim().orElseThrow());
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(outsider)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"When is the release?\"}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(generator);
        when(generator.generate(anyString(), anyString()))
                .thenReturn(answer("E1", "The fictional release is Friday"));
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(viewer)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"When is the release?\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ANSWERED"))
                .andExpect(jsonPath("$.segments[0].citations[0].documentId").value(id.toString()))
                .andExpect(jsonPath("$.segments[0].citations[0].pageNumber").value(2));
    }

    @Test
    void askRejectsFabricatedCitationAndMissingCsrf() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_ask_request"));
        document(owner, project, "The fictional release is Friday after testing.");
        worker.process(jobs.claim().orElseThrow());
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"When is the release?\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(generator);
        when(generator.generate(anyString(), anyString()))
                .thenReturn(answer("E99", "The fictional release is Friday"));
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"When is the release?\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("invalid_model_output"));
    }

    @Test
    void askDiscardsAnswerWhenMembershipOrDocumentChangesDuringGeneration() throws Exception {
        UUID owner = user(); UUID viewer = user(); UUID project = project(owner);
        admin.update("INSERT INTO project_memory.project_memberships(project_id,user_id,role) "
                + "VALUES (?,?,'VIEWER')", project, viewer);
        UUID id = document(owner, project, "The fictional release is Friday after testing.");
        worker.process(jobs.claim().orElseThrow());
        when(generator.generate(anyString(), anyString())).thenAnswer(call -> {
            admin.update("DELETE FROM project_memory.project_memberships WHERE project_id=? AND user_id=?",
                    project, viewer);
            return answer("E1", "The fictional release is Friday");
        });
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(viewer)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"When is the release?\"}"))
                .andExpect(status().isNotFound());
        when(generator.generate(anyString(), anyString())).thenAnswer(call -> {
            admin.update("UPDATE project_memory.documents SET status='DELETION_PENDING', "
                    + "deletion_requested_at=CURRENT_TIMESTAMP WHERE id=?", id);
            return answer("E1", "The fictional release is Friday");
        });
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"When is the release?\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("evidence_changed"));
    }

    @Test
    void askAbstainsWithoutEvidenceAndLimitsEleventhQuestionPerUser() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        for (int index = 0; index < 10; index++) {
            mvc.perform(post("/api/projects/{project}/ask", project).with(actor(owner)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"What is unknown?\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.state").value("INSUFFICIENT_EVIDENCE"));
        }
        verifyNoInteractions(generator);
        mvc.perform(post("/api/projects/{project}/ask", project).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"What is unknown?\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "600"));
    }

    @Test
    void askPromptContainsOnlyTheAuthorizedProjectsPassages() throws Exception {
        UUID owner = user(); UUID otherOwner = user();
        UUID first = project(owner); UUID second = project(otherOwner);
        document(owner, first, "The fictional release is Friday after testing.");
        document(otherOwner, second, "The secret Cobalt release is Monday after testing.");
        worker.process(jobs.claim().orElseThrow());
        worker.process(jobs.claim().orElseThrow());
        when(generator.generate(anyString(), anyString())).thenAnswer(call -> {
            String prompt = call.getArgument(1);
            assertThat(prompt).contains("fictional release is Friday")
                    .doesNotContain("secret Cobalt release");
            return answer("E1", "The fictional release is Friday");
        });
        mvc.perform(post("/api/projects/{project}/ask", first).with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"When is the release?\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ANSWERED"));
    }
}
