package org.apolenkov.application.config.logging;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@DisplayName("MdcFilter")
class MdcFilterTest {

    private static final String EMAIL = "user@example.com";

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Puts a fingerprint of the login into MDC, not the email, and clears it afterwards")
    void shouldPutLoginFingerprintIntoMdc() throws Exception {
        SecurityContextHolder.getContext()
                .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        EMAIL, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        final AtomicReference<String> seen = new AtomicReference<>();

        new MdcFilter()
                .doFilter(
                        new MockHttpServletRequest(),
                        new MockHttpServletResponse(),
                        (request, response) -> seen.set(MDC.get("userRef")));

        assertThat(seen.get()).isEqualTo(LogFingerprint.of(EMAIL)).doesNotContain("@");
        assertThat(MDC.get("userRef")).isNull();
    }

    @Test
    @DisplayName("Keeps a plain client request id and replaces one that could forge log lines")
    void shouldAcceptOnlyPlainClientRequestIds() throws Exception {
        assertThat(requestIdFor("abc-123")).isEqualTo("abc-123");
        assertThat(requestIdFor("x\n2026-01-01 INFO forged line")).hasSize(8).doesNotContain("forged");
    }

    @Test
    @DisplayName("Leaves userRef empty for anonymous requests")
    void shouldNotSetUserRefWithoutAuthentication() throws Exception {
        final AtomicReference<String> seen = new AtomicReference<>("unset");

        new MdcFilter()
                .doFilter(
                        new MockHttpServletRequest(),
                        new MockHttpServletResponse(),
                        (request, response) -> seen.set(MDC.get("userRef")));

        assertThat(seen.get()).isNull();
    }

    private static String requestIdFor(final String header) throws IOException, ServletException {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Request-ID", header);
        final AtomicReference<String> seen = new AtomicReference<>();

        new MdcFilter().doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(MDC.get("requestId")));

        return seen.get();
    }
}
