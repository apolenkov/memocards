package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.service.auth.AuthService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Checks that failed sign-ins are counted by client address on both ways to sign in:
 * a direct {@code POST /login} and the login page, which calls {@code AuthService}.
 */
@DisplayName("Failed sign-in counting integration tests")
class FailedLoginMonitorIntegrationTest extends BaseIntegrationTest {

    private static final String UNKNOWN_USER = "nobody@example.com";
    private static final String WRONG_PASSWORD = "wrong-password";

    // Documentation addresses (RFC 5737), one per test, so the counts of different tests do not mix
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String FORM_LOGIN_CLIENT = "198.51.100.7";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String LOGIN_PAGE_CLIENT = "198.51.100.8";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FailedLoginMonitor monitor;

    @Autowired
    private AuthService authService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("Each failed POST /login is counted once")
    void formLoginFailuresAreCounted() {
        for (int attempt = 0; attempt < 3; attempt++) {
            postLogin(FORM_LOGIN_CLIENT);
        }

        assertThat(monitor.failedAttemptsFrom(FORM_LOGIN_CLIENT)).isEqualTo(3);
    }

    @Test
    @DisplayName("A failed sign-in on the login page is counted once")
    void loginPageFailureIsCountedOnce() {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(LOGIN_PAGE_CLIENT);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThatThrownBy(() -> authService.authenticateAndPersist(UNKNOWN_USER, WRONG_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(monitor.failedAttemptsFrom(LOGIN_PAGE_CLIENT)).isEqualTo(1);
    }

    private void postLogin(final String address) {
        try {
            mvc.perform(post("/login")
                    .param("username", UNKNOWN_USER)
                    .param("password", WRONG_PASSWORD)
                    .with(csrf())
                    .with(request -> {
                        request.setRemoteAddr(address);
                        return request;
                    }));
        } catch (Exception e) {
            throw new IllegalStateException("Login request failed", e);
        }
    }
}
