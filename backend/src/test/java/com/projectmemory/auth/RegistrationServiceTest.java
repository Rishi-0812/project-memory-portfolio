package com.projectmemory.auth;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RegistrationServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final RegistrationService registration = new RegistrationService(users, encoder, verification);

    @Test
    void normalizesEmailAndPassesOnlyAHashToRepository() {
        String password = "a-long-dummy-password-123";
        org.mockito.Mockito.when(users.insertUnverified(any(), eq("alice@example.test"), any())).thenReturn(true);

        registration.register("  Alice@Example.Test  ", password);

        var hash = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(users).insertUnverified(any(), eq("alice@example.test"), hash.capture());
        assertThat(hash.getValue()).isNotEqualTo(password);
        assertThat(encoder.matches(password, hash.getValue())).isTrue();
        verify(verification).issueOnRegistration(any(), eq("alice@example.test"));
    }

    @Test
    void rejectsPasswordsThatBcryptWouldSilentlyTruncate() {
        assertThatThrownBy(() -> registration.register("alice@example.test", "é".repeat(40)))
                .isInstanceOf(InvalidRegistrationException.class);
        org.mockito.Mockito.verifyNoInteractions(users);
    }

    @Test
    void requestDebugStringCannotRevealCredentials() {
        RegisterRequest request = new RegisterRequest("alice@example.test", "a-long-dummy-password-123");
        assertThat(request.toString()).doesNotContain(request.email(), request.password());
    }
}
