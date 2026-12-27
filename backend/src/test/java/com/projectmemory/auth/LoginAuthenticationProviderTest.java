package com.projectmemory.auth;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoginAuthenticationProviderTest {

    private final UserRepository users = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final LoginAuthenticationProvider provider = new LoginAuthenticationProvider(users, encoder);

    @Test
    void authenticatesVerifiedUserWithBcryptAndStoresNoPasswordInPrincipal() {
        UUID id = UUID.randomUUID();
        when(users.findForLogin("learner@example.test"))
                .thenReturn(Optional.of(new UserRepository.LoginUser(id, "learner@example.test",
                        encoder.encode("a-long-dummy-password-123"), true)));

        var result = provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                "  Learner@Example.Test  ", "a-long-dummy-password-123"));

        assertThat(result.isAuthenticated()).isTrue();
        assertThat(result.getPrincipal()).isEqualTo(new AuthenticatedUser(id, "learner@example.test", true));
        assertThat(result.getCredentials()).isNull();
        verify(users).findForLogin("learner@example.test");
    }

    @Test
    void wrongPasswordUnknownEmailAndUnverifiedAccountShareOneFailureType() {
        when(users.findForLogin("known@example.test"))
                .thenReturn(Optional.of(new UserRepository.LoginUser(UUID.randomUUID(), "known@example.test",
                        encoder.encode("a-long-dummy-password-123"), true)));
        when(users.findForLogin("pending@example.test"))
                .thenReturn(Optional.of(new UserRepository.LoginUser(UUID.randomUUID(), "pending@example.test",
                        encoder.encode("a-long-dummy-password-123"), false)));

        for (String email : new String[] { "known@example.test", "unknown@example.test", "pending@example.test" }) {
            assertThatThrownBy(() -> provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                    email, "wrong-password")))
                    .isInstanceOf(BadCredentialsException.class)
                    .hasMessage("Invalid credentials");
        }
        assertThatThrownBy(() -> provider.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                "pending@example.test", "a-long-dummy-password-123")))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessage("Invalid credentials");
    }
}
