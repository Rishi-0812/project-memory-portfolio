package com.projectmemory.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VerificationMailSettingsTest {

    private final VerificationMailSettings configuration = new VerificationMailSettings();

    @Test
    void localProfileCanUseLoopbackMailpitAndFrontendPreviewUrl() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("local");
        var settings = configuration.mailAddressSettings("127.0.0.1", "", "",
                "no-reply@project-memory.local.test", "http://localhost:3000/verify-email", environment);
        assertThat(settings.verificationUrl()).isEqualTo("http://localhost:3000/verify-email");
    }

    @Test
    void defaultProfileRejectsLocalFakeMailAndMissingProductionCredentials() {
        MockEnvironment environment = new MockEnvironment();
        assertThatThrownBy(() -> configuration.mailAddressSettings("127.0.0.1", "", "",
                "no-reply@project-memory.local.test", "http://localhost:3000/verify-email", environment))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> configuration.mailAddressSettings("smtp.example.test", "", "",
                "no-reply@example.test", "https://example.test/verify-email", environment))
                .isInstanceOf(IllegalStateException.class);
    }
}
