package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.service.auth.AuthService;
import org.apolenkov.application.service.user.JdbcUserDetailsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Checks that the user name typed into the sign-in form never carries a line break into the log
 * while it goes through {@code JdbcUserDetailsService} and {@code AuthService}, so a caller
 * cannot forge a log line (CodeQL java/log-injection). The sign-in side that the
 * {@link FailedLoginMonitorLogSanitizationTest} does not see.
 */
@DisplayName("Sign-in flow log sanitization")
class LoginLogSanitizationTest {

    private static final String HOSTILE_USERNAME = "evil\u0001user\r\n2026-12-06 ERROR fake line";
    private static final String CLEANED_USERNAME = "evil_user__2026-12-06 ERROR fake line";
    private static final String HOSTILE_CAUSE = "db failed\r\n2026-12-06 ERROR fake line";
    private static final String CLEANED_CAUSE = "db failed__2026-12-06 ERROR fake line";

    private final AuditLogCapture audit = new AuditLogCapture();
    private final ListAppender<ILoggingEvent> userDetailsServiceLines = new ListAppender<>();
    private final ListAppender<ILoggingEvent> authServiceLines = new ListAppender<>();

    private UserRepository userRepository;
    private AuthenticationConfiguration authenticationConfiguration;
    private AuthenticationManager authenticationManager;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        authenticationConfiguration = mock(AuthenticationConfiguration.class);
        authenticationManager = mock(AuthenticationManager.class);
        attachTo(LoggerFactory.getLogger(JdbcUserDetailsService.class), userDetailsServiceLines);
        attachTo(LoggerFactory.getLogger(AuthService.class), authServiceLines);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        audit.close();
        detachFrom(LoggerFactory.getLogger(JdbcUserDetailsService.class), userDetailsServiceLines);
        detachFrom(LoggerFactory.getLogger(AuthService.class), authServiceLines);
    }

    @Test
    @DisplayName("An unknown user name is logged without line breaks")
    void unknownUserIsLoggedWithoutLineBreaks() {
        when(userRepository.findByEmail(HOSTILE_USERNAME)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new JdbcUserDetailsService(userRepository).loadUserByUsername(HOSTILE_USERNAME))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessage("Bad credentials");

        assertNoLineBreaks();
        assertThat(lines()).anySatisfy(line -> assertThat(line).contains(CLEANED_USERNAME));
    }

    @Test
    @DisplayName("A repository failure is logged with the user name and the message without line breaks")
    void repositoryFailureIsLoggedWithoutLineBreaks() {
        when(userRepository.findByEmail(HOSTILE_USERNAME)).thenThrow(new IllegalStateException(HOSTILE_CAUSE));

        assertThatThrownBy(() -> new JdbcUserDetailsService(userRepository).loadUserByUsername(HOSTILE_USERNAME))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessage("Bad credentials");

        assertNoLineBreaks();
        assertThat(lines())
                .anySatisfy(line -> assertThat(line).contains(CLEANED_USERNAME).contains(CLEANED_CAUSE));
    }

    @Test
    @DisplayName("A failed sign-in is logged without line breaks")
    void failedSignInIsLoggedWithoutLineBreaks() throws Exception {
        when(authenticationConfiguration.getAuthenticationManager()).thenReturn(authenticationManager);
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() ->
                        new AuthService(authenticationConfiguration).authenticateAndPersist(HOSTILE_USERNAME, "wrong"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid username or password");

        assertNoLineBreaks();
        assertThat(lines()).anySatisfy(line -> assertThat(line).contains(CLEANED_USERNAME));
    }

    @Test
    @DisplayName("A successful sign-in is logged without line breaks")
    void successfulSignInIsLoggedWithoutLineBreaks() throws Exception {
        when(authenticationConfiguration.getAuthenticationManager()).thenReturn(authenticationManager);
        when(authenticationManager.authenticate(any()))
                .thenReturn(new UsernamePasswordAuthenticationToken("user@example.com", null, List.of()));

        new AuthService(authenticationConfiguration).authenticateAndPersist(HOSTILE_USERNAME, "right");

        assertNoLineBreaks();
        assertThat(lines()).anySatisfy(line -> assertThat(line).contains(CLEANED_USERNAME));
    }

    private void assertNoLineBreaks() {
        final List<String> lines = lines();
        assertThat(lines).isNotEmpty();
        assertThat(lines).allSatisfy(line -> {
            assertThat(line).doesNotContain("\n").doesNotContain("\r");
        });
    }

    private List<String> lines() {
        final List<String> lines = new ArrayList<>(audit.messages());
        userDetailsServiceLines.list.forEach(event -> lines.add(event.getFormattedMessage()));
        authServiceLines.list.forEach(event -> lines.add(event.getFormattedMessage()));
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
