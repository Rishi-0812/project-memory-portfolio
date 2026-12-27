package com.projectmemory.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import org.springframework.mail.MailException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmailVerificationService {

    static final Duration TOKEN_LIFETIME = Duration.ofMinutes(30);
    static final Duration RESEND_COOLDOWN = Duration.ofMinutes(5);

    private final UserRepository users;
    private final VerificationTokenRepository tokens;
    private final VerificationTokenGenerator generator;
    private final VerificationEmailSender emailSender;
    private final Clock clock;

    @Autowired
    public EmailVerificationService(UserRepository users, VerificationTokenRepository tokens,
            VerificationTokenGenerator generator, VerificationEmailSender emailSender) {
        this(users, tokens, generator, emailSender, Clock.systemUTC());
    }

    EmailVerificationService(UserRepository users, VerificationTokenRepository tokens,
            VerificationTokenGenerator generator, VerificationEmailSender emailSender, Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.generator = generator;
        this.emailSender = emailSender;
        this.clock = clock;
    }

    // Runs inside RegistrationService.register's transaction.
    public void issueOnRegistration(UUID userId, String normalizedEmail) {
        issue(userId, normalizedEmail);
    }

    @Transactional
    public void resend(String email) {
        emailSender.checkAvailable();
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        users.lockByEmail(normalizedEmail).ifPresent(user -> {
            if (user.verified()) {
                return;
            }
            Instant now = clock.instant();
            if (tokens.latestCreatedAt(user.id())
                    .filter(last -> now.isBefore(last.plus(RESEND_COOLDOWN))).isPresent()) {
                return;
            }
            tokens.revokeOutstanding(user.id(), now);
            issue(user.id(), user.email());
        });
    }

    @Transactional
    public void verify(String rawToken) {
        String hash = generator.hash(rawToken);
        UUID userId = tokens.findUserId(hash).orElseThrow(InvalidVerificationException::new);
        // Lock the user before the token in both verify and resend. Concurrent
        // requests serialize on the same user and cannot replay or revoke a race.
        UserRepository.UserState user = users.lockById(userId).orElseThrow(InvalidVerificationException::new);
        VerificationTokenRepository.TokenState token = tokens.lockByHash(hash)
                .orElseThrow(InvalidVerificationException::new);
        Instant now = clock.instant();
        if (user.verified() || !token.userId().equals(user.id()) || !token.activeAt(now)
                || !tokens.consume(hash, now) || !users.markVerified(user.id())) {
            throw new InvalidVerificationException();
        }
        tokens.revokeOutstanding(user.id(), now);
    }

    private void issue(UUID userId, String email) {
        String raw = generator.generate();
        Instant now = clock.instant();
        tokens.insert(userId, generator.hash(raw), now, now.plus(TOKEN_LIFETIME));
        try {
            emailSender.send(email, raw);
        } catch (MailException failure) {
            // Runtime failure rolls back user/token creation or resend revocation.
            // Never propagate SMTP details that could include message contents.
            throw new VerificationDeliveryException();
        }
    }
}
