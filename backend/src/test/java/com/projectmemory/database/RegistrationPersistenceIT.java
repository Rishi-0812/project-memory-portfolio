package com.projectmemory.database;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.projectmemory.auth.RegistrationService;
import com.projectmemory.auth.VerificationEmailSender;
import com.projectmemory.auth.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("local")
class RegistrationPersistenceIT {

    @MockitoBean
    private VerificationEmailSender emailSender;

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

    @Autowired
    private RegistrationService registration;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MockMvc mvc;

    @Test
    void v2MigrationCreatesUsersTableAndHistoryEntry() {
        Integer tableCount = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_schema = 'project_memory' and table_name = 'users'",
                Integer.class);
        Integer migrationCount = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '2' and success", Integer.class);

        assertThat(tableCount).isEqualTo(1);
        assertThat(migrationCount).isEqualTo(1);
        assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
    }

    @Test
    void registrationPersistsNormalizedUnverifiedUserAndHash() {
        String email = "User-" + UUID.randomUUID() + "@Example.Test";
        String normalized = email.toLowerCase(java.util.Locale.ROOT);
        String password = "a-long-dummy-password-123";

        registration.register(email, password);

        var row = jdbc.queryForMap(
                "select id, email, password_hash, email_verified, created_at, updated_at "
                        + "from project_memory.users where email = ?", normalized);
        assertThat(row.get("id")).isInstanceOf(UUID.class);
        assertThat(row.get("email")).isEqualTo(normalized);
        assertThat(row.get("password_hash")).isNotEqualTo(password);
        assertThat(encoder.matches(password, (String) row.get("password_hash"))).isTrue();
        assertThat(row.get("email_verified")).isEqualTo(false);
        assertThat(row.get("created_at")).isNotNull();
        assertThat(row.get("updated_at")).isNotNull();
    }

    @Test
    void publicApiWritesAnUnverifiedUserWithoutCreatingALoginSession() throws Exception {
        String email = "api-" + UUID.randomUUID() + "@example.test";
        String body = "{\"email\":\"" + email
                + "\",\"password\":\"a-long-dummy-password-123\"}";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("registration_received"))
                .andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("registration_received"))
                .andExpect(header().doesNotExist("Set-Cookie"));

        Boolean verified = jdbc.queryForObject(
                "select email_verified from project_memory.users where email = ?", Boolean.class, email);
        assertThat(verified).isFalse();
        Integer count = jdbc.queryForObject(
                "select count(*) from project_memory.users where email = ?", Integer.class, email);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void databaseRejectsDuplicateEmailAndRepositoryResolvesTheRace() {
        String email = "duplicate-" + UUID.randomUUID() + "@example.test";
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();

        var first = CompletableFuture.supplyAsync(
                () -> users.insertUnverified(firstId, email, "test-hash"));
        var second = CompletableFuture.supplyAsync(
                () -> users.insertUnverified(secondId, email, "test-hash"));
        assertThat((first.join() ? 1 : 0) + (second.join() ? 1 : 0)).isEqualTo(1);

        Integer count = jdbc.queryForObject(
                "select count(*) from project_memory.users where email = ?", Integer.class, email);
        assertThat(count).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update(
                "insert into project_memory.users (id, email, password_hash) values (?, ?, ?)",
                UUID.randomUUID(), "  " + email.toUpperCase(java.util.Locale.ROOT) + "  ", "test-hash"))
                .isInstanceOf(DuplicateKeyException.class);
    }
}
