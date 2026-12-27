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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(VerificationController.class)
@Import({ SecurityConfiguration.class, VerificationExceptionHandler.class })
class VerificationControllerTest {

    @MockitoBean
    private LoginAuthenticationProvider loginProvider;

    private static final String TOKEN = "A".repeat(43);

    @Autowired private MockMvc mvc;
    @MockitoBean private EmailVerificationService verification;
    @MockitoBean private RegistrationRateLimiter rateLimiter;

    @BeforeEach
    void allowRequests() {
        when(rateLimiter.allow(anyString())).thenReturn(true);
    }

    @Test
    void validTokenVerifiesWithoutCsrfSessionOrTokenDisclosure() throws Exception {
        var result = mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + TOKEN + "\"}"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
        verify(verification).verify(TOKEN);
    }

    @Test
    void invalidExpiredAndReusedTokensGetSamePublicError() throws Exception {
        for (String reason : new String[] { "invalid", "expired", "reused" }) {
            doThrow(new InvalidVerificationException()).when(verification).verify(TOKEN);
            mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"" + TOKEN + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_verification"));
        }
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"short\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void resendUsesGenericResponseAndIsRateLimited() throws Exception {
        var result = mvc.perform(post("/api/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"demo@example.test\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("verification_requested"))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();
        assertThat(result.getRequest().getSession(false)).isNull();
        verify(verification).resend("demo@example.test");

        when(rateLimiter.allow(anyString())).thenReturn(false);
        mvc.perform(post("/api/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"missing@example.test\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void malformedRequestDoesNotReachService() throws Exception {
        mvc.perform(post("/api/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bad\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(verification);
    }
}
