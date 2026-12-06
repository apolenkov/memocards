package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.UnsupportedEncodingException;
import org.apolenkov.application.BaseIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Checks which actuator endpoints are open without login, which need the ADMIN role,
 * and that responses carry the security headers.
 */
@DisplayName("Actuator access integration tests")
class ActuatorSecurityIntegrationTest extends BaseIntegrationTest {

    private static final String METRICS = "/actuator/metrics";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Health is open without login")
    void healthIsPublic() {
        assertThat(statusOf("/actuator/health")).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    @DisplayName("Metrics redirect an anonymous visitor to login")
    void metricsNeedLogin() {
        assertThat(statusOf(METRICS)).isEqualTo(HttpStatus.FOUND.value());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("Metrics are closed to a regular user")
    void metricsClosedToUser() {
        assertThat(statusOf(METRICS)).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("Metrics are open to an admin")
    void metricsOpenToAdmin() {
        assertThat(statusOf(METRICS)).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("Health details are hidden from a regular user")
    void healthDetailsHiddenFromUser() {
        assertThat(bodyOf("/actuator/health")).contains("\"status\"").doesNotContain("components");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("Health details are shown to an admin")
    void healthDetailsShownToAdmin() {
        assertThat(bodyOf("/actuator/health")).contains("components", "db");
    }

    @Test
    @DisplayName("Responses carry the content security policy")
    void responsesCarryContentSecurityPolicy() {
        final MockHttpServletResponse response = responseOf("/actuator/health");

        assertThat(response.getHeader("Content-Security-Policy"))
                .isEqualTo(SecurityConfig.CONTENT_SECURITY_POLICY)
                .contains("frame-ancestors 'none'", "object-src 'none'");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    private String bodyOf(final String path) {
        try {
            return responseOf(path).getContentAsString();
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("Cannot read body: " + path, e);
        }
    }

    private int statusOf(final String path) {
        return responseOf(path).getStatus();
    }

    private MockHttpServletResponse responseOf(final String path) {
        try {
            return mvc.perform(get(path)).andReturn().getResponse();
        } catch (Exception e) {
            throw new IllegalStateException("Request failed: " + path, e);
        }
    }
}
