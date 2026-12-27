package com.projectmemory.auth;

import java.util.Optional;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.projectmemory.config.SecurityConfiguration;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SessionController.class)
@Import({ SecurityConfiguration.class, LoginAuthenticationProvider.class, SessionExceptionHandler.class })
class SessionControllerTest {

    private static final String LOGIN_JSON = """
            {"email":"Learner@Example.Test","password":"a-long-dummy-password-123"}
            """;

    @Autowired private MockMvc mvc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private Environment environment;
    @MockitoBean private UserRepository users;
    @MockitoBean private LoginRateLimiter rateLimiter;

    @BeforeEach
    void prepareUser() {
        when(rateLimiter.allow(anyString(), anyString())).thenReturn(true);
        when(users.findForLogin("learner@example.test"))
                .thenReturn(Optional.of(new UserRepository.LoginUser(
                        UUID.fromString("00000000-0000-0000-0000-000000000123"), "learner@example.test",
                        encoder.encode("a-long-dummy-password-123"), true)));
    }

    private String token(HttpSession session) throws Exception {
        var request = get("/api/auth/csrf");
        if (session != null) {
            request.session((MockHttpSession) session);
        }
        var result = mvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.token");
    }

    @Test
    void csrfBootstrapSuccessfulLoginMeAndLogoutRotateAndInvalidateSession() throws Exception {
        var bootstrap = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) bootstrap.getRequest().getSession(false);
        assertThat(session).isNotNull();
        String originalSessionId = session.getId();
        String csrf = JsonPath.read(bootstrap.getResponse().getContentAsString(), "$.token");

        mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.email").value("learner@example.test"))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        assertThat(session.getId()).isNotEqualTo(originalSessionId);

        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("00000000-0000-0000-0000-000000000123"))
                .andExpect(jsonPath("$.password").doesNotExist());

        mvc.perform(post("/api/auth/logout").session(session))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").session(session).header("X-CSRF-TOKEN", csrf))
                .andExpect(status().isForbidden());
        String refreshedCsrf = token(session);
        assertThat(refreshedCsrf).isNotEqualTo(csrf);
        mvc.perform(post("/api/auth/logout").session(session).header("X-CSRF-TOKEN", refreshedCsrf))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void missingCsrfAndRejectedAnonymousRequestDoNotCreateSessions() throws Exception {
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(LOGIN_JSON))
                .andExpect(status().isForbidden()).andReturn();
        assertThat(login.getRequest().getSession(false)).isNull();
        verifyNoInteractions(users);

        var unknown = mvc.perform(post("/api/not-implemented"))
                .andExpect(status().isForbidden()).andReturn();
        assertThat(unknown.getRequest().getSession(false)).isNull();
    }

    @Test
    void failuresShareSafeResponseAndDoNotAuthenticateTheBootstrapSession() throws Exception {
        var bootstrap = mvc.perform(get("/api/auth/csrf")).andReturn();
        var session = (MockHttpSession) bootstrap.getRequest().getSession(false);
        String csrf = JsonPath.read(bootstrap.getResponse().getContentAsString(), "$.token");
        for (String body : new String[] {
                "{\"email\":\"learner@example.test\",\"password\":\"incorrect\"}",
                "{\"email\":\"missing@example.test\",\"password\":\"incorrect\"}" }) {
            mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", csrf)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("invalid_credentials"));
            mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"bad\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rateLimitStopsCredentialLookup() throws Exception {
        when(rateLimiter.allow(anyString(), anyString())).thenReturn(false);
        var bootstrap = mvc.perform(get("/api/auth/csrf")).andReturn();
        var session = (MockHttpSession) bootstrap.getRequest().getSession(false);
        String csrf = JsonPath.read(bootstrap.getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_JSON))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "600"));
        verifyNoInteractions(users);
    }

    @Test
    void defaultProfileKeepsHostOnlySecureHttpOnlySessionCookie() {
        assertThat(environment.getProperty("server.servlet.session.cookie.name")).isEqualTo("__Host-PMSESSION");
        assertThat(environment.getProperty("server.servlet.session.cookie.secure")).isEqualTo("true");
        assertThat(environment.getProperty("server.servlet.session.cookie.http-only")).isEqualTo("true");
        assertThat(environment.getProperty("server.servlet.session.cookie.same-site")).isEqualTo("lax");
        assertThat(environment.getProperty("server.servlet.session.cookie.path")).isEqualTo("/");
        assertThat(environment.getProperty("server.servlet.session.timeout")).isEqualTo("30m");
    }
}
