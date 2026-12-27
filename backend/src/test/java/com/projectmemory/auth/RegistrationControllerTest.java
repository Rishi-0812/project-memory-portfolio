package com.projectmemory.auth;

import com.projectmemory.config.SecurityConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RegistrationController.class)
@Import({ SecurityConfiguration.class, RegistrationExceptionHandler.class })
class RegistrationControllerTest {

    private static final String VALID_JSON = """
            {"email":"Alice@Example.Test","password":"a-long-dummy-password-123"}
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private RegistrationService registration;

    @MockitoBean
    private RegistrationRateLimiter rateLimiter;

    @MockitoBean
    private LoginAuthenticationProvider loginProvider;

    @BeforeEach
    void allowRequests() {
        when(rateLimiter.allow(anyString())).thenReturn(true);
    }

    @Test
    void acceptsRegistrationWithoutCsrfTokenAndDisclosesNoSensitiveFields() throws Exception {
        var result = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("registration_received"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
        verify(registration).register("Alice@Example.Test", "a-long-dummy-password-123");
    }

    @Test
    void rejectsInvalidInputsWithoutReflectingThePassword() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","password":"short"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_registration"))
                .andExpect(jsonPath("$.password").doesNotExist());
        verifyNoInteractions(registration);
    }

    @Test
    void returnsTheSamePublicResponseForDuplicateAttempts() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("registration_received"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("registration_received"));
    }

    @Test
    void returnsSanitizedDatabaseErrors() throws Exception {
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("private database detail"))
                .when(registration).register(anyString(), anyString());

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("registration_unavailable"))
                .andExpect(jsonPath("$.message").value("Registration is temporarily unavailable."));
    }

    @Test
    void limitsRegistrationAndDeniesOtherRoutes() throws Exception {
        when(rateLimiter.allow(anyString())).thenReturn(false);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_JSON))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "600"));
        verifyNoInteractions(registration);

        mvc.perform(get("/api/auth/register"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectedUnsafeRequestDoesNotCreateAServerSession() throws Exception {
        var result = mvc.perform(post("/api/not-implemented"))
                .andExpect(status().isForbidden())
                .andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
    }
}
