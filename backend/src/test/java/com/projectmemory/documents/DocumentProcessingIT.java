package com.projectmemory.documents;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.jayway.jsonpath.JsonPath;
import com.projectmemory.auth.AuthenticatedUser;
import com.projectmemory.auth.VerificationEmailSender;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class DocumentProcessingIT {
    private static final String WORKER_PASSWORD = "test-worker-password-for-containers-12345";
    private static final Path STORAGE = Path.of("target", "document-processing-it").toAbsolutePath();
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
        registry.add("project-memory.documents.storage-root", STORAGE::toString);
        registry.add("project-memory.documents.processing.initial-delay-ms", () -> "600000");
    }

    @Autowired MockMvc mvc;
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired DocumentProcessingRepository jobs;
    @Autowired DocumentProcessingWorker worker;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean VerificationEmailSender emailSender;
    private JdbcTemplate admin;

    @BeforeEach
    void setup() {
        admin = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        admin.update("UPDATE project_memory.document_processing_jobs SET status = 'CANCELLED', "
                + "lease_token = NULL, lease_until = NULL WHERE status IN ('PENDING', 'PROCESSING')");
    }

    private UUID user() {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.users(id, email, password_hash, email_verified) "
                + "VALUES (?, ?, 'test-hash', TRUE)", id, id + "@example.test");
        return id;
    }

    private UUID project(UUID owner) {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.projects(id, name, created_by) VALUES (?, 'Fictional project', ?)",
                id, owner);
        admin.update("INSERT INTO project_memory.project_memberships(project_id, user_id, role) "
                + "VALUES (?, ?, 'OWNER')", id, owner);
        return id;
    }

    private void member(UUID project, UUID user, String role) {
        admin.update("INSERT INTO project_memory.project_memberships(project_id, user_id, role) VALUES (?, ?, ?)",
                project, user, role);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor actor(UUID id) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(id, id + "@example.test", true), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private byte[] pdf(String... texts) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (String text : texts) {
                PDPage page = new PDPage(); document.addPage(page);
                if (!text.isBlank()) {
                    try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                        content.beginText();
                        content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                        content.newLineAtOffset(50, 700); content.showText(text); content.endText();
                    }
                }
            }
            document.save(output); return output.toByteArray();
        }
    }

    private UUID upload(UUID owner, UUID project, byte[] pdf) throws Exception {
        String body = mvc.perform(multipart("/api/projects/{project}/documents", project)
                .file(new MockMultipartFile("file", "fictional.pdf", "application/pdf", pdf))
                .with(actor(owner)).with(csrf())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.processingStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    @Test
    void processesPagesAndRlsHidesChunksFromOtherProjects() throws Exception {
        UUID owner = user(); UUID outsider = user(); UUID project = project(owner); UUID other = project(outsider);
        UUID id = upload(owner, project, pdf("First page", "Second page"));
        var claim = jobs.claim().orElseThrow();
        assertThat(claim.documentId()).isEqualTo(id);
        worker.process(claim);
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs WHERE document_id = ?",
                String.class, id)).isEqualTo("READY");
        assertThat(admin.query("SELECT page_number, content FROM project_memory.document_chunks "
                + "WHERE document_id = ? ORDER BY ordinal", (rs, row) -> rs.getInt(1) + ":" + rs.getString(2), id))
                .containsExactly("1:First page", "2:Second page");
        mvc.perform(get("/api/projects/{project}/documents/{id}", project, id).with(actor(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.processingStatus").value("READY"));
        Integer hidden = new TransactionTemplate(transactions).execute(tx -> {
            jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class,
                    outsider.toString());
            jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class,
                    other.toString());
            return jdbc.queryForObject("SELECT count(*) FROM project_memory.document_chunks WHERE document_id = ?",
                    Integer.class, id);
        });
        assertThat(hidden).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_memory.document_chunks", Integer.class)).isZero();
    }

    @Test
    void claimIsExclusiveAndStaleWorkerCannotPublishAfterRecovery() throws Exception {
        UUID owner = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf("Recover me"));
        var oldClaim = jobs.claim().orElseThrow();
        assertThat(jobs.claim()).isEmpty();
        admin.update("UPDATE project_memory.document_processing_jobs SET lease_until = CURRENT_TIMESTAMP - INTERVAL '1 second' "
                + "WHERE document_id = ?", id);
        var recovered = jobs.claim().orElseThrow();
        assertThat(recovered.leaseToken()).isNotEqualTo(oldClaim.leaseToken());
        assertThat(jobs.complete(oldClaim, List.of())).isFalse();
        worker.process(recovered);
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs WHERE document_id = ?",
                String.class, id)).isEqualTo("READY");
    }

    @Test
    void deletionCancelsClaimAndErasesChunksBeforeOriginalPurge() throws Exception {
        UUID owner = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf("Private content"));
        var claim = jobs.claim().orElseThrow();
        worker.process(claim);
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.document_chunks WHERE document_id = ?",
                Integer.class, id)).isEqualTo(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("projectMemoryAuthenticatedAt", Instant.now());
        mvc.perform(delete("/api/projects/{project}/documents/{id}", project, id)
                .with(actor(owner)).with(csrf()).session(session)).andExpect(status().isAccepted());
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.document_chunks WHERE document_id = ?",
                Integer.class, id)).isZero();
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs WHERE document_id = ?",
                String.class, id)).isEqualTo("CANCELLED");
        assertThat(jobs.complete(claim, List.of())).isFalse();
    }

    @Test
    void retryRequiresMemberAndCsrfAndStopsAfterThreeAutomaticAttempts() throws Exception {
        UUID owner = user(); UUID viewer = user(); UUID outsider = user(); UUID project = project(owner);
        member(project, viewer, "VIEWER");
        UUID id = upload(owner, project, pdf("Retry me"));
        for (int attempt = 1; attempt <= 3; attempt++) {
            var claim = jobs.claim().orElseThrow();
            assertThat(jobs.fail(claim, new ProcessingFailure("PROCESSING_ERROR", true))).isTrue();
            if (attempt < 3) admin.update("UPDATE project_memory.document_processing_jobs "
                    + "SET next_attempt_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE document_id = ?", id);
        }
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs WHERE document_id = ?",
                String.class, id)).isEqualTo("FAILED");
        mvc.perform(post("/api/projects/{project}/documents/{id}/processing/retry", project, id)
                .with(actor(owner))).andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{project}/documents/{id}/processing/retry", project, id)
                .with(actor(viewer)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{project}/documents/{id}/processing/retry", project, id)
                .with(actor(outsider)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/api/projects/{project}/documents/{id}/processing/retry", project, id)
                .with(actor(owner)).with(csrf())).andExpect(status().isTooManyRequests());
        admin.update("UPDATE project_memory.document_processing_jobs "
                + "SET processed_at = CURRENT_TIMESTAMP - INTERVAL '6 minutes' WHERE document_id = ?", id);
        mvc.perform(post("/api/projects/{project}/documents/{id}/processing/retry", project, id)
                .with(actor(owner)).with(csrf())).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.processingStatus").value("PENDING"));
        assertThat(admin.queryForObject("SELECT manual_retries FROM project_memory.document_processing_jobs "
                + "WHERE document_id = ?", Integer.class, id)).isEqualTo(1);
        admin.update("UPDATE project_memory.document_processing_jobs SET status = 'FAILED', "
                + "processed_at = CURRENT_TIMESTAMP - INTERVAL '6 minutes' WHERE document_id = ?", id);
        mvc.perform(post("/api/projects/{project}/documents/{id}/processing/retry", project, id)
                .with(actor(owner)).with(csrf())).andExpect(status().isAccepted());
        admin.update("UPDATE project_memory.document_processing_jobs SET status = 'FAILED', "
                + "processed_at = CURRENT_TIMESTAMP - INTERVAL '6 minutes' WHERE document_id = ?", id);
        mvc.perform(post("/api/projects/{project}/documents/{id}/processing/retry", project, id)
                .with(actor(owner)).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void workerRoleHasOnlyNarrowFunctionCapabilities() throws Exception {
        UUID owner = user(); UUID project = project(owner); upload(owner, project, pdf("Private"));
        JdbcTemplate restricted = new JdbcTemplate(new DriverManagerDataSource(
                postgres.getJdbcUrl(), "project_memory_worker", WORKER_PASSWORD));
        assertThat(restricted.queryForObject("SELECT rolbypassrls FROM pg_roles "
                + "WHERE rolname = 'project_memory_worker'", Boolean.class)).isFalse();
        assertThat(restricted.queryForObject("SELECT has_table_privilege(current_user, "
                + "'project_memory.document_chunks', 'SELECT')", Boolean.class)).isFalse();
        assertThat(restricted.queryForObject("SELECT has_table_privilege(current_user, "
                + "'project_memory.document_chunks', 'INSERT')", Boolean.class)).isFalse();
        assertThatThrownBy(() -> restricted.queryForObject("SELECT count(*) FROM project_memory.document_chunks",
                Integer.class)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jobs.claim()).isPresent();
    }

    @Test
    void failedProcessingRemovesAnyStaleChunks() throws Exception {
        UUID owner = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf("Only current output"));
        var claim = jobs.claim().orElseThrow();
        admin.update("INSERT INTO project_memory.document_chunks "
                + "(id, document_id, project_id, ordinal, page_number, start_offset, end_offset, content) "
                + "VALUES (?, ?, ?, 0, 1, 0, 5, 'stale')", UUID.randomUUID(), id, project);
        assertThat(jobs.fail(claim, new ProcessingFailure("INVALID_PDF", false))).isTrue();
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs "
                + "WHERE document_id = ?", String.class, id)).isEqualTo("FAILED");
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.document_chunks "
                + "WHERE document_id = ?", Integer.class, id)).isZero();
        // Simulate an unexpected stale row left by an operator or future migration.
        admin.update("INSERT INTO project_memory.document_chunks "
                + "(id, document_id, project_id, ordinal, page_number, start_offset, end_offset, content) "
                + "VALUES (?, ?, ?, 0, 1, 0, 5, 'stale')", UUID.randomUUID(), id, project);
        Integer visible = new TransactionTemplate(transactions).execute(tx -> {
            jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class,
                    owner.toString());
            jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class,
                    project.toString());
            return jdbc.queryForObject("SELECT count(*) FROM project_memory.document_chunks WHERE document_id = ?",
                    Integer.class, id);
        });
        assertThat(visible).isZero();
    }

    @Test
    void directDatabaseFunctionsRejectMissingMembership() throws Exception {
        UUID owner = user(); UUID outsider = user(); UUID project = project(owner);
        UUID failed = upload(owner, project, pdf("Retry denied"));
        assertThat(jobs.fail(jobs.claim().orElseThrow(), new ProcessingFailure("INVALID_PDF", false))).isTrue();
        UUID deleting = upload(owner, project, pdf("Cancel denied"));
        admin.update("UPDATE project_memory.documents SET status = 'DELETION_PENDING', "
                + "deletion_requested_at = CURRENT_TIMESTAMP WHERE id = ?", deleting);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class,
                    outsider.toString());
            jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class,
                    project.toString());
            assertThat(jdbc.queryForObject("SELECT project_memory.retry_document_processing(?)",
                    String.class, failed)).isEqualTo("UNAVAILABLE");
            assertThat(jdbc.queryForObject("SELECT project_memory.cancel_document_processing(?)",
                    Boolean.class, deleting)).isFalse();
        });
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs "
                + "WHERE document_id = ?", String.class, failed)).isEqualTo("FAILED");
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs "
                + "WHERE document_id = ?", String.class, deleting)).isEqualTo("PENDING");
    }

    @Test
    void imageOnlyPdfReportsNoTextWithoutChunks() throws Exception {
        UUID owner = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf(""));
        worker.process(jobs.claim().orElseThrow());
        mvc.perform(get("/api/projects/{project}/documents/{id}", project, id).with(actor(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.processingStatus").value("NO_TEXT"));
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.document_chunks WHERE document_id = ?",
                Integer.class, id)).isZero();
    }

    @Test
    void deletionWhileClaimedPreventsAnyLaterChunkPublication() throws Exception {
        UUID owner = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf("Private text"));
        var claim = jobs.claim().orElseThrow();
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("projectMemoryAuthenticatedAt", Instant.now());
        mvc.perform(delete("/api/projects/{project}/documents/{id}", project, id)
                .with(actor(owner)).with(csrf()).session(session)).andExpect(status().isAccepted());
        assertThat(jobs.complete(claim,
                List.of(new DocumentChunker.Chunk(0, 1, 0, 7, "Private")))).isFalse();
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.document_chunks WHERE document_id = ?",
                Integer.class, id)).isZero();
    }

    @RepeatedTest(5)
    void twoWorkersCannotClaimTheSameJob() throws Exception {
        UUID owner = user(); UUID project = project(owner); upload(owner, project, pdf("One claim"));
        CountDownLatch start = new CountDownLatch(1);
        try (var threads = Executors.newFixedThreadPool(2)) {
            var first = threads.submit(() -> { start.await(); return jobs.claim(); });
            var second = threads.submit(() -> { start.await(); return jobs.claim(); });
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .filteredOn(java.util.Optional::isPresent).hasSize(1);
        }
    }

    @Test
    void renewedLeaseExtendsOwnershipButThirdAbandonedAttemptBecomesFailed() throws Exception {
        UUID owner = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf("Interrupted"));
        var first = jobs.claim().orElseThrow();
        assertThat(jobs.renew(first)).isTrue();
        assertThat(admin.queryForObject("SELECT lease_until > CURRENT_TIMESTAMP + INTERVAL '80 seconds' "
                + "FROM project_memory.document_processing_jobs WHERE document_id = ?", Boolean.class, id)).isTrue();
        for (int attempt = 1; attempt <= 3; attempt++) {
            admin.update("UPDATE project_memory.document_processing_jobs "
                    + "SET lease_until = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE document_id = ?", id);
            if (attempt < 3) {
                var next = jobs.claim().orElseThrow();
                assertThat(next.leaseToken()).isNotEqualTo(first.leaseToken());
                first = next;
            }
        }
        assertThat(jobs.claim()).isEmpty();
        assertThat(admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs "
                + "WHERE document_id = ?", String.class, id)).isEqualTo("FAILED");
    }
}
