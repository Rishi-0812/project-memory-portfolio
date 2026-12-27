package com.projectmemory.auth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import jakarta.mail.MessagingException;

import com.projectmemory.auth.VerificationMailSettings.MailAddressSettings;

@Component
public class VerificationEmailSender {

    private final JavaMailSender mail;
    private final MailAddressSettings settings;

    public VerificationEmailSender(JavaMailSender mail, MailAddressSettings settings) {
        this.mail = mail;
        this.settings = settings;
    }

    public void send(String email, String token) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(email);
        message.setFrom(settings.from());
        message.setSubject("Verify your Project Memory email");
        message.setText("Open this link within 30 minutes to verify your email:\n"
                + settings.verificationUrl() + "#token="
                + URLEncoder.encode(token, StandardCharsets.UTF_8)
                + "\n\nIf you did not request this, you can ignore this message.");
        mail.send(message);
    }

    public void checkAvailable() {
        // Check before looking up a resend address, so an SMTP outage produces
        // the same public error for known and unknown accounts.
        if (!(mail instanceof JavaMailSenderImpl smtp)) {
            throw new VerificationDeliveryException();
        }
        try {
            smtp.testConnection();
        } catch (MessagingException failure) {
            throw new VerificationDeliveryException();
        }
    }
}
