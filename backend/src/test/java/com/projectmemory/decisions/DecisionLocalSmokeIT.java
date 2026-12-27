package com.projectmemory.decisions;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.projectmemory.auth.AuthenticatedUser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.util.FileSystemUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Opt-in local smoke: real PDF extraction and Ollama, disposable PostgreSQL and storage. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
@EnabledIfEnvironmentVariable(named = "PROJECT_MEMORY_RUN_DECISION_SMOKE", matches = "true")
class DecisionLocalSmokeIT {
    private static final Path STORAGE = Path.of("target", "decision-smoke-" + UUID.randomUUID()).toAbsolutePath();
    @Container static PostgreSQLContainer postgres = new PostgreSQLContainer(
            org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:0.8.7-pg17-trixie")
                    .asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "project_memory_runtime");
        registry.add("spring.datasource.password", () -> "fictional-runtime-password-for-smoke");
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("project-memory.database.runtime-password", () -> "fictional-runtime-password-for-smoke");
        registry.add("project-memory.database.worker-password", () -> "fictional-worker-password-for-smoke");
        registry.add("project-memory.documents.storage-root", STORAGE::toString);
        registry.add("project-memory.embeddings.initial-delay-ms", () -> "600000");
        registry.add("project-memory.decisions.initial-delay-ms", () -> "600000");
        registry.add("project-memory.documents.processing.initial-delay-ms", () -> "100");
        registry.add("project-memory.documents.processing.poll-ms", () -> "200");
    }

    @Autowired MockMvc mvc;
    @Autowired Flyway flyway;
    @Autowired DecisionJobRepository jobs;
    @Autowired DecisionDetectionWorker worker;
    @Autowired DecisionExtractionProvider extractor;

    @AfterAll
    static void removeOnlySmokeStorage() throws Exception {
        FileSystemUtils.deleteRecursively(STORAGE);
    }

    @Test
    void realModelProducesReviewableSuggestionsFromFictionalPdfs() throws Exception {
        assertThat(extractor).isInstanceOf(OllamaDecisionExtractionProvider.class);
        JdbcTemplate admin = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        UUID owner = user(admin), viewer = user(admin), outsider = user(admin);
        UUID project = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.projects(id,name,created_by) VALUES (?,'Fictional Atlas',?)",
                project, owner);
        admin.update("INSERT INTO project_memory.project_memberships(project_id,user_id,role) VALUES (?,?,?)",
                project, owner, "OWNER");
        admin.update("INSERT INTO project_memory.project_memberships(project_id,user_id,role) VALUES (?,?,?)",
                project, viewer, "VIEWER");

        byte[] firstPdf = pdf("The Atlas team decided to use PostgreSQL for the project database.");
        UUID approvedSource = upload(owner, project, firstPdf);
        UUID rejectedSource = upload(owner, project, pdf(
                "In the signed meeting record, the team agreed that PDF uploads are limited to 20 MiB."));
        waitForReady(admin, approvedSource);
        waitForReady(admin, rejectedSource);

        mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan", project, approvedSource)
                .with(actor(viewer)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan", project, approvedSource)
                .with(actor(outsider)).with(csrf())).andExpect(status().isNotFound());
        scanAndExtract(owner, project, approvedSource);
        scanAndExtract(owner, project, rejectedSource);

        var proposed = mvc.perform(get("/api/projects/{p}/decision-suggestions", project).with(actor(owner)))
                .andExpect(status().isOk()).andReturn();
        String body = proposed.getResponse().getContentAsString();
        UUID toApprove = suggestionFor(body, approvedSource);
        UUID toReject = suggestionFor(body, rejectedSource);
        assertThat(JsonPath.<List<String>>read(body, "$[?(@.id=='" + toApprove + "')].status"))
                .containsExactly("PENDING");
        List<String> approvalWording = JsonPath.read(body,
                "$[?(@.id=='" + toApprove + "')].statement");
        List<String> rejectionWording = JsonPath.read(body,
                "$[?(@.id=='" + toReject + "')].statement");
        assertThat(approvalWording).hasSize(1);
        assertThat(rejectionWording).hasSize(1);
        assertThat(approvalWording.getFirst()).contains("PostgreSQL");
        assertThat(rejectionWording.getFirst()).contains("20 MiB");
        mvc.perform(get("/api/projects/{p}/decision-suggestions", project).with(actor(outsider)))
                .andExpect(status().isNotFound());

        String approved = mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/approve",
                project, toApprove).with(actor(owner)).with(csrf()).session(recent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID decision = UUID.fromString(JsonPath.read(approved, "$.id"));
        mvc.perform(post("/api/projects/{p}/decision-suggestions/{s}/reject", project, toReject)
                .with(actor(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"reason\":\"Fictional smoke review\"}"))
                .andExpect(status().isNoContent());

        String register = mvc.perform(get("/api/projects/{p}/decisions", project).with(actor(viewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(decision.toString()))
                .andExpect(jsonPath("$[0].origin").value("SUGGESTION"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].evidence[0].documentId").value(approvedSource.toString()))
                .andExpect(jsonPath("$[0].evidence[0].pageNumber").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(register, "$[0].evidence[0].quote"))
                .isNotBlank();
        mvc.perform(get("/api/projects/{p}/documents/{d}", project, approvedSource)
                .with(actor(viewer))).andExpect(status().isOk());
        mvc.perform(get("/api/projects/{p}/documents/{d}/download", project, approvedSource)
                .with(actor(viewer))).andExpect(status().isOk())
                .andExpect(content().bytes(firstPdf));
        mvc.perform(get("/api/projects/{p}/documents/{d}", project, approvedSource)
                .with(actor(outsider))).andExpect(status().isNotFound());
        mvc.perform(get("/api/projects/{p}/decisions", project).with(actor(outsider)))
                .andExpect(status().isNotFound());
        assertThat(admin.queryForObject("SELECT status FROM project_memory.decision_suggestions WHERE id=?",
                String.class, toReject)).isEqualTo("REJECTED");
        assertThat(admin.queryForObject("SELECT count(*) FROM project_memory.decisions WHERE suggestion_id=?",
                Integer.class, toReject)).isZero();
    }

    private UUID user(JdbcTemplate admin) {
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO project_memory.users(id,email,password_hash,email_verified) "
                + "VALUES (?,?,'fictional-test-hash',TRUE)", id, id + "@example.test");
        return id;
    }

    private RequestPostProcessor actor(UUID id) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(id, id + "@example.test", true), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private MockHttpSession recent() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("projectMemoryAuthenticatedAt", Instant.now());
        return session;
    }

    private byte[] pdf(String text) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText(text);
                content.endText();
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    private UUID upload(UUID owner, UUID project, byte[] pdf) throws Exception {
        String body = mvc.perform(multipart("/api/projects/{p}/documents", project)
                .file(new MockMultipartFile("file", "fictional-decision.pdf", "application/pdf", pdf))
                .with(actor(owner)).with(csrf())).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    private void waitForReady(JdbcTemplate admin, UUID document) throws Exception {
        Instant deadline = Instant.now().plusSeconds(30);
        while (Instant.now().isBefore(deadline)) {
            String state = admin.queryForObject("SELECT status FROM project_memory.document_processing_jobs "
                    + "WHERE document_id=?", String.class, document);
            if ("READY".equals(state)) return;
            assertThat(state).isIn("PENDING", "PROCESSING");
            Thread.sleep(200);
        }
        throw new AssertionError("Fictional PDF extraction did not become READY within 30 seconds.");
    }

    private void scanAndExtract(UUID owner, UUID project, UUID document) throws Exception {
        String scan = mvc.perform(post("/api/projects/{p}/documents/{d}/decision-scan", project, document)
                .with(actor(owner)).with(csrf())).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(scan, "$.id"));
        var claim = jobs.claim().orElseThrow();
        assertThat(claim.jobId()).isEqualTo(id);
        worker.process(claim);
        mvc.perform(get("/api/projects/{p}/decision-scans/{j}", project, id).with(actor(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETE"))
                .andExpect(jsonPath("$.candidateCount").value(1));
    }

    private UUID suggestionFor(String response, UUID source) {
        List<String> ids = JsonPath.read(response,
                "$[?(@.documentId=='" + source + "')].id");
        assertThat(ids).hasSize(1);
        return UUID.fromString(ids.getFirst());
    }
}
