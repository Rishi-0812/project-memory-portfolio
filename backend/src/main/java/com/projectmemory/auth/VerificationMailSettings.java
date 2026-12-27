package com.projectmemory.auth;

import java.net.URI;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class VerificationMailSettings {

    @Bean
    MailAddressSettings mailAddressSettings(
            @Value("${spring.mail.host:}") String smtpHost,
            @Value("${spring.mail.username:}") String smtpUsername,
            @Value("${spring.mail.password:}") String smtpPassword,
            @Value("${project-memory.mail.from:}") String from,
            @Value("${project-memory.mail.verification-url:}") String verificationUrl,
            Environment environment) {
        boolean local = Arrays.asList(environment.getActiveProfiles()).contains("local");
        URI url;
        try {
            url = URI.create(verificationUrl);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Configure a valid verification URL");
        }
        if (smtpHost.isBlank() || from.isBlank() || url.getHost() == null
                || url.getRawQuery() != null || url.getRawFragment() != null) {
            throw new IllegalStateException("Configure SMTP host, sender, and verification URL");
        }
        if (!local && (!"https".equalsIgnoreCase(url.getScheme())
                || smtpUsername.isBlank() || smtpPassword.isBlank()
                || smtpHost.equalsIgnoreCase("localhost") || smtpHost.equals("127.0.0.1")
                || url.getHost().equalsIgnoreCase("localhost")
                || url.getHost().endsWith(".local.test"))) {
            throw new IllegalStateException("Non-local email requires a real SMTP host and HTTPS verification URL");
        }
        if (local && !("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))) {
            throw new IllegalStateException("Unsupported local verification URL scheme");
        }
        return new MailAddressSettings(from, verificationUrl);
    }

    public record MailAddressSettings(String from, String verificationUrl) {
    }
}
