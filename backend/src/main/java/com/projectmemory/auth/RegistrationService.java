package com.projectmemory.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService verification;

    public RegistrationService(UserRepository users, PasswordEncoder passwordEncoder,
            EmailVerificationService verification) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.verification = verification;
    }

    @Transactional
    public void register(String email, String password) {
        // BCrypt truncates after 72 bytes. Reject longer inputs rather than silently
        // treating different passwords with the same first 72 bytes as equivalent.
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new InvalidRegistrationException();
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        String passwordHash = passwordEncoder.encode(password);
        // A database unique constraint decides the race between simultaneous requests.
        // Both outcomes receive the same public response to limit account enumeration.
        UUID userId = UUID.randomUUID();
        if (users.insertUnverified(userId, normalizedEmail, passwordHash)) {
            verification.issueOnRegistration(userId, normalizedEmail);
        }
    }
}
