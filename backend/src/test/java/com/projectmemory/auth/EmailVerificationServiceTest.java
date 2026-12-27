package com.projectmemory.auth;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EmailVerificationServiceTest {

    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final UUID userId = UUID.randomUUID();
    private final UserRepository users = mock(UserRepository.class);
    private final VerificationTokenRepository tokens = mock(VerificationTokenRepository.class);
    private final VerificationTokenGenerator generator = mock(VerificationTokenGenerator.class);
    private final VerificationEmailSender sender = mock(VerificationEmailSender.class);
    private final EmailVerificationService service = new EmailVerificationService(
            users, tokens, generator, sender, Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void issuesThirtyMinuteTokenAndEmailsOnlyRawValue() {
        when(generator.generate()).thenReturn("raw-token");
        when(generator.hash("raw-token")).thenReturn("hash-only");

        service.issueOnRegistration(userId, "demo@example.test");

        verify(tokens).insert(userId, "hash-only", now, now.plusSeconds(1800));
        verify(sender).send("demo@example.test", "raw-token");
    }

    @Test
    void rejectsExpiredReusedRevokedAndAlreadyVerifiedTokens() {
        when(generator.hash("raw-token")).thenReturn("hash-only");
        when(tokens.findUserId("hash-only")).thenReturn(Optional.of(userId));
        when(users.lockById(userId)).thenReturn(Optional.of(
                new UserRepository.UserState(userId, "demo@example.test", false)));
        for (var state : new VerificationTokenRepository.TokenState[] {
                new VerificationTokenRepository.TokenState(userId, now, null, null),
                new VerificationTokenRepository.TokenState(userId, now.plusSeconds(60), now.minusSeconds(1), null),
                new VerificationTokenRepository.TokenState(userId, now.plusSeconds(60), null, now.minusSeconds(1)) }) {
            when(tokens.lockByHash("hash-only")).thenReturn(Optional.of(state));
            assertThatThrownBy(() -> service.verify("raw-token"))
                    .isInstanceOf(InvalidVerificationException.class);
        }
        verify(tokens, never()).consume(any(), any());
        when(users.lockById(userId)).thenReturn(Optional.of(
                new UserRepository.UserState(userId, "demo@example.test", true)));
        assertThatThrownBy(() -> service.verify("raw-token"))
                .isInstanceOf(InvalidVerificationException.class);
    }

    @Test
    void resendHidesUnknownAccountAndHonorsUserCooldown() {
        service.resend("missing@example.test");
        when(users.lockByEmail("demo@example.test")).thenReturn(Optional.of(
                new UserRepository.UserState(userId, "demo@example.test", false)));
        when(tokens.latestCreatedAt(userId)).thenReturn(Optional.of(now.minusSeconds(60)));
        service.resend(" Demo@Example.Test ");
        verify(sender, never()).send(any(), any());
    }

    @Test
    void mailFailurePropagatesOnlySanitizedException() {
        when(generator.generate()).thenReturn("raw-token");
        when(generator.hash("raw-token")).thenReturn("hash-only");
        doThrow(new MailSendException("raw-token private SMTP detail"))
                .when(sender).send(eq("demo@example.test"), eq("raw-token"));

        assertThatThrownBy(() -> service.issueOnRegistration(userId, "demo@example.test"))
                .isInstanceOf(VerificationDeliveryException.class)
                .hasNoCause()
                .hasMessageNotContaining("raw-token");
    }

    @Test
    void smtpOutageRejectsUnknownAndKnownResendBeforeAccountLookup() {
        doThrow(new VerificationDeliveryException()).when(sender).checkAvailable();
        assertThatThrownBy(() -> service.resend("missing@example.test"))
                .isInstanceOf(VerificationDeliveryException.class);
        assertThatThrownBy(() -> service.resend("demo@example.test"))
                .isInstanceOf(VerificationDeliveryException.class);
        verifyNoInteractions(users);
    }
}
