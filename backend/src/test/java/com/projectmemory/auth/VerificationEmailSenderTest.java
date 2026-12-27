package com.projectmemory.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class VerificationEmailSenderTest {

    @Test
    void keepsTokenInUrlFragmentAndSendsOnlyToRequestedAddress() {
        JavaMailSender mail = mock(JavaMailSender.class);
        var sender = new VerificationEmailSender(mail,
                new VerificationMailSettings.MailAddressSettings(
                        "no-reply@project-memory.local.test", "http://localhost:3000/verify-email"));
        sender.send("learner@example.test", "url-safe-token");

        var message = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly("learner@example.test");
        assertThat(message.getValue().getText()).contains("#token=url-safe-token")
                .doesNotContain("?token=");
    }
}
