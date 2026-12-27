package com.projectmemory.config;

import com.projectmemory.auth.LoginAuthenticationProvider;
import com.projectmemory.health.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import({ LocalCorsConfiguration.class, SecurityConfiguration.class })
@ActiveProfiles("local")
class LocalCorsConfigurationTest {

    @MockitoBean
    private LoginAuthenticationProvider loginProvider;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private Environment environment;

    @Test
    void allowsOnlyConfiguredLocalOriginWithoutCredentials() throws Exception {
        mvc.perform(get("/api/health").header("Origin", "http://localhost:3000"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));

        mvc.perform(get("/api/health").header("Origin", "https://untrusted.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void allowsCredentialedAuthRequestsOnlyFromTheLocalFrontend() throws Exception {
        assertThat(environment.getProperty("server.servlet.session.cookie.name")).isEqualTo("PMSESSION_LOCAL");
        assertThat(environment.getProperty("server.servlet.session.cookie.secure")).isEqualTo("false");
        mvc.perform(options("/api/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type,X-CSRF-TOKEN"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options("/api/auth/login")
                        .header("Origin", "https://untrusted.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsOnlyTheLocalFrontendToCallProjectCollectionAndMemberWrites() throws Exception {
        for (String path : new String[] { "/api/projects", "/api/projects/example/members" }) {
            mvc.perform(options(path)
                            .header("Origin", "http://localhost:3000")
                            .header("Access-Control-Request-Method", path.endsWith("members") ? "PATCH" : "POST")
                            .header("Access-Control-Request-Headers", "Content-Type,X-CSRF-TOKEN"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                    .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
            mvc.perform(options(path)
                            .header("Origin", "https://untrusted.example")
                            .header("Access-Control-Request-Method", "POST"))
                    .andExpect(status().isForbidden());
        }
    }
}
