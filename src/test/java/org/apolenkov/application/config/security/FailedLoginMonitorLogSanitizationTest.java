package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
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
 * Each log the monitor writes is checked on its own, with its own number of events, and the
 * hostile values go through every writing place, including the line of a refused sign-in.
 */
@DisplayName("FailedLoginMonitor log sanitization")
class FailedLoginMonitorLogSanitizationTest {

    // Every hostile value carries control characters a log line must not receive: \u0001 and the
    // U+2028/U+2029 separators in the user name, CRLF in the user agent and in the client address
    private static final String HOSTILE_USERNAME = "evil\u0001user\u2028one\u2029two\n2026-12-06 ERROR fake line";
    private static final String HOSTILE_USER_AGENT = "curl\r\n2026-12-06 ERROR forged entry";
    private static final String HOSTILE_CLIENT =
            DocumentationAddresses.SANITIZATION_CLIENT + "\r\n2026-12-06 ERROR forged from address";

    // What LogText.clean must leave of each hostile value: control characters replaced one by one
    private static final String CLEANED_USERNAME = "evil_user_one_two_2026-12-06 ERROR fake line";
    private static final String CLEANED_USER_AGENT = "curl__2026-12-06 ERROR forged entry";
    private static final String CLEANED_CLIENT =
            DocumentationAddresses.SANITIZATION_CLIENT + "__2026-12-06 ERROR forged from address";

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
    @DisplayName("A failure and a refusal from a hostile request are logged without line breaks")
    void failureIsLoggedWithoutLineBreaks() {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(HOSTILE_CLIENT);
        request.addHeader("User-Agent", HOSTILE_USER_AGENT);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            monitor.onAuthenticationFailure(new AuthenticationFailureBadCredentialsEvent(
                    UsernamePasswordAuthenticationToken.unauthenticated(HOSTILE_USERNAME, "wrong"),
                    new BadCredentialsException("Bad credentials")));
            monitor.logRefusal(HOSTILE_USERNAME, HOSTILE_CLIENT);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        // One failure at the limit writes to the audit log the failure line and the alert line,
        // the refusal adds a third one; the alert adds one line to the security log and the
        // failure one line to the log of the monitor itself
        assertThat(audit.messages()).hasSize(3);
        assertThat(messages(securityLines)).hasSize(1);
        assertThat(messages(applicationLines)).hasSize(1);

        assertThat(audit.messages()).allSatisfy(FailedLoginMonitorLogSanitizationTest::assertSingleLine);
        assertThat(messages(securityLines)).allSatisfy(FailedLoginMonitorLogSanitizationTest::assertSingleLine);
        assertThat(messages(applicationLines)).allSatisfy(FailedLoginMonitorLogSanitizationTest::assertSingleLine);

        // Every hostile value identifies the attempt where it is expected, only its
        // control characters are gone
        assertThat(audit.messages())
                .anySatisfy(line -> assertThat(line)
                        .contains("Failed login attempt")
                        .contains(CLEANED_USERNAME)
                        .contains(CLEANED_CLIENT));
        assertThat(audit.messages())
                .anySatisfy(line -> assertThat(line)
                        .contains("Sign-in refused")
                        .contains(CLEANED_USERNAME)
                        .contains(CLEANED_CLIENT));
        assertThat(messages(securityLines))
                .singleElement()
                .satisfies(line -> assertThat(line)
                        .contains("SECURITY ALERT")
                        .contains(CLEANED_USERNAME)
                        .contains(CLEANED_CLIENT)
                        .contains(CLEANED_USER_AGENT));
        assertThat(messages(applicationLines))
                .singleElement()
                .satisfies(line -> assertThat(line)
                        .contains("Authentication failure")
                        .contains(CLEANED_CLIENT)
                        .contains(CLEANED_USER_AGENT));
    }

    /**
     * Asserts a logged line carries neither a line break nor a control or separator character.
     *
     * @param line a formatted log message
     */
    private static void assertSingleLine(final String line) {
        assertThat(line)
                .doesNotContain("\r")
                .doesNotContain("\n")
                .doesNotContain("\u2028")
                .doesNotContain("\u2029")
                .doesNotContain("\u0001");
    }

    private static List<String> messages(final ListAppender<ILoggingEvent> appender) {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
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
