package com.projectmemory.documents;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.projectmemory.auth.AuthenticatedUser;
import com.projectmemory.auth.VerificationEmailSender;
import org.flywaydb.core.Flyway;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
class DocumentsIT {
    private static final Path STORAGE = Path.of("target", "documents-it").toAbsolutePath();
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
        registry.add("project-memory.database.worker-password", () -> "test-worker-password-for-containers-12345");
        registry.add("project-memory.documents.processing.initial-delay-ms", () -> "600000");
        registry.add("project-memory.documents.storage-root", STORAGE::toString);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired Flyway flyway;
    @Autowired DocumentRepository documents;
    @Autowired PlatformTransactionManager transactions;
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

    private UUID project(UUID owner) throws Exception {
        String json = mvc.perform(post("/api/projects").with(actor(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Documents project\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    private void add(UUID owner, UUID project, UUID account, String role) throws Exception {
        mvc.perform(post("/api/projects/{id}/members", project).with(actor(owner)).with(csrf())
                .session(recentSession()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + account + "@example.test\",\"role\":\"" + role + "\"}"))
                .andExpect(status().isCreated());
    }

    private byte[] pdf() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
    }

    private UUID upload(UUID actor, UUID project, byte[] content) throws Exception {
        String json = mvc.perform(multipart("/api/projects/{id}/documents", project)
                .file(new MockMultipartFile("file", "fictional-plan.pdf", "application/pdf", content))
                .with(actor(actor)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalFilename").value("fictional-plan.pdf"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    @Test
    void ownerAndMemberUploadAndViewerDownloadsIdenticalPrivateBytes() throws Exception {
        UUID owner = user(); UUID member = user(); UUID viewer = user(); UUID project = project(owner);
        add(owner, project, member, "MEMBER");
        add(owner, project, viewer, "VIEWER");
        byte[] original = pdf(); UUID id = upload(owner, project, original);
        UUID memberDocument = upload(member, project, original);
        mvc.perform(get("/api/projects/{project}/documents", project).with(actor(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/projects/{project}/documents/{id}", project, memberDocument)
                .with(actor(viewer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.uploadedBy").value(member.toString()));
        mvc.perform(get("/api/projects/{project}/documents/{id}", project, id).with(actor(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.storageKey").doesNotExist());
        byte[] downloaded = mvc.perform(get("/api/projects/{project}/documents/{id}/download", project, id)
                .with(actor(viewer))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(downloaded).isEqualTo(original);
        try (var files = Files.list(STORAGE)) {
            assertThat(files.filter(path -> path.toString().endsWith(".pdf")).count()).isGreaterThan(0);
        }
    }

    @Test
    void viewerAndNonmemberCannotUploadOrDeleteAndForeignProjectCannotRead() throws Exception {
        UUID owner = user(); UUID viewer = user(); UUID outsider = user(); UUID otherOwner = user();
        UUID project = project(owner); UUID other = project(otherOwner);
        add(owner, project, viewer, "VIEWER");
        UUID id = upload(owner, project, pdf());
        MockMultipartFile file = new MockMultipartFile("file", "fictional.pdf", "application/pdf", pdf());
        mvc.perform(multipart("/api/projects/{id}/documents", project).file(file)
                .with(actor(viewer)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/projects/{project}/documents/{id}", project, id)
                .with(actor(viewer)).with(csrf()).session(recentSession())).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/projects/{id}/documents", project).file(file)
                .with(actor(outsider)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/projects/{project}/documents/{id}/download", project, id)
                .with(actor(outsider))).andExpect(status().isNotFound());
        mvc.perform(get("/api/projects/{project}/documents/{id}", other, id)
                .with(actor(otherOwner))).andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidUnsafeEmptyAndOversizedUploadsAndMissingCsrf() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        mvc.perform(multipart("/api/projects/{id}/documents", project)
                .file(new MockMultipartFile("file", "bad.pdf", "application/pdf", "not a pdf".getBytes()))
                .with(actor(owner)).with(csrf())).andExpect(status().isUnprocessableContent());
        mvc.perform(multipart("/api/projects/{id}/documents", project)
                .file(new MockMultipartFile("file", "../bad.pdf", "application/pdf", pdf()))
                .with(actor(owner)).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/projects/{id}/documents", project)
                .file(new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]))
                .with(actor(owner)).with(csrf())).andExpect(status().isUnprocessableContent());
        mvc.perform(multipart("/api/projects/{id}/documents", project)
                .file(new MockMultipartFile("file", "wrong.pdf", "text/plain", pdf()))
                .with(actor(owner)).with(csrf())).andExpect(status().isUnsupportedMediaType());
        mvc.perform(multipart("/api/projects/{id}/documents", project)
                .file(new MockMultipartFile("file", "large.pdf", "application/pdf", new byte[20 * 1024 * 1024 + 1]))
                .with(actor(owner)).with(csrf())).andExpect(status().isPayloadTooLarge());
        mvc.perform(multipart("/api/projects/{id}/documents", project)
                .file(new MockMultipartFile("file", "good.pdf", "application/pdf", pdf()))
                .with(actor(owner))).andExpect(status().isForbidden());
    }

    @Test
    void deletionNeedsRecentLoginAndImmediatelyBlocksDownloadThenPurges() throws Exception {
        UUID owner = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf());
        JdbcTemplate migrationJdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        String key = migrationJdbc.queryForObject("SELECT storage_key FROM project_memory.documents WHERE id = ?",
                String.class, id);
        assertThat(Files.exists(STORAGE.resolve(key))).isTrue();
        mvc.perform(delete("/api/projects/{project}/documents/{id}", project, id)
                .with(actor(owner)).with(csrf())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("reauth_required"));
        mvc.perform(delete("/api/projects/{project}/documents/{id}", project, id)
                .with(actor(owner)).with(csrf()).session(recentSession())).andExpect(status().isAccepted());
        mvc.perform(get("/api/projects/{project}/documents/{id}/download", project, id)
                .with(actor(owner))).andExpect(status().isNotFound());
        mvc.perform(get("/api/projects/{project}/documents", project).with(actor(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        assertThat(Files.exists(STORAGE.resolve(key))).isFalse();
        assertThat(migrationJdbc.queryForObject("SELECT status FROM project_memory.documents WHERE id = ?",
                String.class, id)).isEqualTo("DELETED");
        assertThat(migrationJdbc.queryForObject("SELECT storage_key FROM project_memory.documents WHERE id = ?",
                String.class, id)).isNull();
    }

    @Test
    void documentRlsRejectsMissingAndWrongProjectContext() throws Exception {
        UUID owner = user(); UUID other = user(); UUID project = project(owner); UUID id = upload(owner, project, pdf());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_memory.documents", Integer.class)).isZero();
        Integer foreign = new TransactionTemplate(transactions).execute(status -> {
            jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class, other.toString());
            jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class, project.toString());
            return jdbc.queryForObject("SELECT count(*) FROM project_memory.documents WHERE id = ?",
                    Integer.class, id);
        });
        assertThat(foreign).isZero();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO project_memory.documents "
                + "(id, project_id, original_filename, storage_key, size_bytes, uploaded_by) "
                + "VALUES (?, ?, 'forged.pdf', ?, 10, ?)", UUID.randomUUID(), project,
                UUID.randomUUID().toString().replace("-", "") + ".pdf", other))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void rlsDoesNotLetViewerChangeDocumentStatus() throws Exception {
        UUID owner = user(); UUID viewer = user(); UUID project = project(owner);
        add(owner, project, viewer, "VIEWER");
        UUID id = upload(owner, project, pdf());
        Integer changed = new TransactionTemplate(transactions).execute(status -> {
            jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class, viewer.toString());
            jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class, project.toString());
            return jdbc.update("UPDATE project_memory.documents SET status = 'DELETION_PENDING', "
                    + "deletion_requested_at = CURRENT_TIMESTAMP WHERE id = ?", id);
        });
        assertThat(changed).isZero();
    }

    @Test
    void failedPurgeAttemptRotatesBehindOtherPendingDocuments() throws Exception {
        UUID owner = user(); UUID project = project(owner);
        UUID first = upload(owner, project, pdf());
        UUID second = upload(owner, project, pdf());
        JdbcTemplate migrationJdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        migrationJdbc.update("UPDATE project_memory.documents SET status = 'DELETION_PENDING', "
                + "deletion_requested_at = CURRENT_TIMESTAMP - INTERVAL '2 minutes' WHERE id = ?", first);
        migrationJdbc.update("UPDATE project_memory.documents SET status = 'DELETION_PENDING', "
                + "deletion_requested_at = CURRENT_TIMESTAMP - INTERVAL '1 minute' WHERE id = ?", second);
        assertThat(documents.pending(50)).extracting(DocumentRepository.PendingPurge::id)
                .containsExactly(first, second);
        documents.markPurgeAttempt(first);
        assertThat(documents.pending(50)).extracting(DocumentRepository.PendingPurge::id)
                .containsExactly(second, first);
        assertThat(migrationJdbc.queryForObject("SELECT purge_attempted_at IS NOT NULL "
                + "FROM project_memory.documents WHERE id = ?", Boolean.class, first)).isTrue();
    }
}
