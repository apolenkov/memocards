package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.List;
import org.apolenkov.application.testsupport.DocumentationAddresses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Checks that values taken from a request (user name, client address, user agent) never carry
 * a line break into the log, so a caller cannot forge a log line (CodeQL java/log-injection).
 */
@DisplayName("FailedLoginMonitor log sanitization")
class FailedLoginMonitorLogSanitizationTest {

    private static final String CLIENT = DocumentationAddresses.SANITIZATION_CLIENT;
    private static final String HOSTILE_USERNAME = "evil\u0001user\n2026-12-06 ERROR fake line";
    private static final String HOSTILE_USER_AGENT = "curl\r\n2026-12-06 ERROR forged entry";

    private final AuditLogCapture audit = new AuditLogCapture();
    private final ListAppender<ILoggingEvent> securityLines = new ListAppender<>();
    private final ListAppender<ILoggingEvent> applicationLines = new ListAppender<>();

    private FailedLoginMonitor monitor;

    @BeforeEach
    void setUp() {
        monitor = new FailedLoginMonitor();
        // One failure reaches the limit, so a single event also raises the alert
        ReflectionTestUtils.setField(monitor, "maxFailedAttempts", 1);
        ReflectionTestUtils.setField(monitor, "failedAttemptsWindowMinutes", 15);
        attachTo(LoggerFactory.getLogger("org.apolenkov.application.security"), securityLines);
        attachTo(LoggerFactory.getLogger(FailedLoginMonitor.class), applicationLines);
    }

    @AfterEach
    void tearDown() {
        audit.close();
        detachFrom(LoggerFactory.getLogger("org.apolenkov.application.security"), securityLines);
        detachFrom(LoggerFactory.getLogger(FailedLoginMonitor.class), applicationLines);
    }

    @Test
    @DisplayName("A failure from a hostile request is logged without line breaks")
    void failureIsLoggedWithoutLineBreaks() {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(CLIENT);
        request.addHeader("User-Agent", HOSTILE_USER_AGENT);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            monitor.onAuthenticationFailure(new AuthenticationFailureBadCredentialsEvent(
                    UsernamePasswordAuthenticationToken.unauthenticated(HOSTILE_USERNAME, "wrong"),
                    new BadCredentialsException("Bad credentials")));
            monitor.logRefusal(HOSTILE_USERNAME, CLIENT);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        final List<String> lines = loggedLines();
        assertThat(lines).isNotEmpty();
        assertThat(lines).allSatisfy(line -> {
            assertThat(line).doesNotContain("\n").doesNotContain("\r");
        });
        // The hostile values still identify the attempt, only their control characters are gone
        assertThat(lines).anySatisfy(line -> assertThat(line).contains("evil_user_2026-12-06 ERROR fake line"));
        assertThat(lines).anySatisfy(line -> assertThat(line).contains("curl__2026-12-06 ERROR forged entry"));
    }

    private List<String> loggedLines() {
        final List<String> lines = new ArrayList<>(audit.messages());
        securityLines.list.forEach(event -> lines.add(event.getFormattedMessage()));
        applicationLines.list.forEach(event -> lines.add(event.getFormattedMessage()));
        return lines;
    }

    private static void attachTo(final org.slf4j.Logger logger, final ListAppender<ILoggingEvent> appender) {
        appender.start();
        ((Logger) logger).addAppender(appender);
    }

    private static void detachFrom(final org.slf4j.Logger logger, final ListAppender<ILoggingEvent> appender) {
        ((Logger) logger).detachAppender(appender);
        appender.stop();
    }
}
