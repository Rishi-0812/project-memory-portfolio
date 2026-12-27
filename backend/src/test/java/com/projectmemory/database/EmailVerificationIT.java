package com.projectmemory.database;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.jayway.jsonpath.JsonPath;
import com.projectmemory.auth.EmailVerificationService;
import com.projectmemory.auth.InvalidVerificationException;
import com.projectmemory.auth.RegistrationService;
import com.projectmemory.auth.VerificationDeliveryException;
import com.projectmemory.auth.VerificationEmailSender;
import com.projectmemory.auth.VerificationTokenGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class EmailVerificationIT {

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

    @Autowired private JdbcTemplate jdbc;
    @Autowired private RegistrationService registration;
    @Autowired private EmailVerificationService verification;
    @Autowired private VerificationTokenGenerator generator;
    @Autowired private MockMvc mvc;
    @Value("${local.server.port}") private int port;
    @MockitoBean private VerificationEmailSender sender;

    @Test
    void v3StoresOnlyTokenHashesAndRegistersUnverifiedAccount() {
        String email = randomEmail();
        registration.register(email, "a-long-dummy-password-123");
        String raw = firstSentToken(email);
        String hash = jdbc.queryForObject("SELECT t.token_hash FROM project_memory.email_verification_tokens t "
                + "JOIN project_memory.users u ON u.id = t.user_id WHERE u.email = ?", String.class, email);
        assertThat(hash).isEqualTo(generator.hash(raw)).isNotEqualTo(raw);
        assertThat(jdbc.queryForObject("SELECT email_verified FROM project_memory.users WHERE email = ?",
                Boolean.class, email)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '3' AND success",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void verificationConsumesOnceAndCannotRevertVerifiedAccount() {
        String email = randomEmail();
        registration.register(email, "a-long-dummy-password-123");
        String raw = firstSentToken(email);

        verification.verify(raw);
        assertThat(jdbc.queryForObject("SELECT email_verified FROM project_memory.users WHERE email = ?",
                Boolean.class, email)).isTrue();
        assertThatThrownBy(() -> verification.verify(raw)).isInstanceOf(InvalidVerificationException.class);
        verification.resend(email);
        assertThat(jdbc.queryForObject("SELECT email_verified FROM project_memory.users WHERE email = ?",
                Boolean.class, email)).isTrue();
        verify(sender, times(1)).send(anyString(), anyString());
    }

    @Test
    void expiredAndRevokedTokensCannotVerify() throws Exception {
        String email = randomEmail();
        registration.register(email, "a-long-dummy-password-123");
        String raw = firstSentToken(email);
        jdbc.update("UPDATE project_memory.email_verification_tokens "
                + "SET created_at = ?, expires_at = ? WHERE token_hash = ?",
                OffsetDateTime.ofInstant(Instant.now().minusSeconds(3600), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.now().minusSeconds(1), ZoneOffset.UTC), generator.hash(raw));
        assertThatThrownBy(() -> verification.verify(raw)).isInstanceOf(InvalidVerificationException.class);
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + raw + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_verification"));
        verification.resend(email);
        assertThatThrownBy(() -> verification.verify(raw)).isInstanceOf(InvalidVerificationException.class);
        verification.resend(email);
        verify(sender, times(2)).send(anyString(), anyString());
    }

    @Test
    void concurrentClicksAllowExactlyOneConsumption() {
        String email = randomEmail();
        registration.register(email, "a-long-dummy-password-123");
        String raw = firstSentToken(email);
        var first = CompletableFuture.supplyAsync(() -> tryVerify(raw));
        var second = CompletableFuture.supplyAsync(() -> tryVerify(raw));
        assertThat((first.join() ? 1 : 0) + (second.join() ? 1 : 0)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_memory.email_verification_tokens "
                + "WHERE token_hash = ? AND consumed_at IS NOT NULL", Integer.class, generator.hash(raw))).isEqualTo(1);
    }

    @Test
    void deliveryFailureRollsBackNewAccountAndToken() {
        String email = randomEmail();
        doThrow(new MailSendException("simulated delivery failure")).when(sender).send(anyString(), anyString());
        assertThatThrownBy(() -> registration.register(email, "a-long-dummy-password-123"))
                .isInstanceOf(VerificationDeliveryException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_memory.users WHERE email = ?",
                Integer.class, email)).isZero();
    }

    @Test
    void duplicateRegistrationAndUnknownResendReturnGenericResponses() throws Exception {
        String email = randomEmail();
        String body = "{\"email\":\"" + email + "\",\"password\":\"a-long-dummy-password-123\"}";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());
        verify(sender, times(1)).send(anyString(), anyString());
        mvc.perform(post("/api/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"missing-" + UUID.randomUUID() + "@example.test\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("verification_requested"));
        verify(sender, times(1)).send(anyString(), anyString());
    }

    @Test
    void apiVerifiesOnceAndRejectsReplayWithoutCreatingASession() throws Exception {
        String email = randomEmail();
        registration.register(email, "a-long-dummy-password-123");
        String raw = firstSentToken(email);
        String body = "{\"token\":\"" + raw + "\"}";

        var result = mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNoContent()).andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_verification"));
    }

    @Test
    void failedResendKeepsPriorTokenValid() {
        String email = randomEmail();
        registration.register(email, "a-long-dummy-password-123");
        String raw = firstSentToken(email);
        jdbc.update("UPDATE project_memory.email_verification_tokens SET created_at = ? WHERE token_hash = ?",
                OffsetDateTime.ofInstant(Instant.now().minusSeconds(600), ZoneOffset.UTC), generator.hash(raw));
        doThrow(new MailSendException("simulated delivery failure")).when(sender).send(anyString(), anyString());

        assertThatThrownBy(() -> verification.resend(email)).isInstanceOf(VerificationDeliveryException.class);
        verification.verify(raw);
        assertThat(jdbc.queryForObject("SELECT email_verified FROM project_memory.users WHERE email = ?",
                Boolean.class, email)).isTrue();
    }

    @Test
    void loginUsesPersistedVerificationStateAndPasswordHash() throws Exception {
        String email = randomEmail();
        registration.register(email, "a-long-dummy-password-123");
        String rawVerificationToken = firstSentToken(email);
        var bootstrap = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) bootstrap.getRequest().getSession(false);
        String csrf = JsonPath.read(bootstrap.getResponse().getContentAsString(), "$.token");
        String body = "{\"email\":\"" + email + "\",\"password\":\"a-long-dummy-password-123\"}";

        mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());

        verification.verify(rawVerificationToken);
        mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));
    }

    @Test
    void localHttpCsrfBootstrapIssuesIsolatedHttpOnlySessionCookie() throws Exception {
        var response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/csrf"))
                        .GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).isEqualTo(200);
        String cookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(cookie).startsWith("PMSESSION_LOCAL=")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .doesNotContain("; Secure");
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
    }

    private boolean tryVerify(String raw) {
        try {
            verification.verify(raw);
            return true;
        } catch (InvalidVerificationException rejected) {
            return false;
        }
    }

    private String firstSentToken(String email) {
        var captor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(sender).send(org.mockito.ArgumentMatchers.eq(email), captor.capture());
        return captor.getValue();
    }

    private String randomEmail() {
        return "verify-" + UUID.randomUUID() + "@example.test";
    }
}
