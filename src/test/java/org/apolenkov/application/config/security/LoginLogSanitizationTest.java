package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.List;
import java.util.Optional;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.service.auth.AuthService;
import org.apolenkov.application.service.user.JdbcUserDetailsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Checks that the user name typed into the sign-in form and the message of the failure never carry
 * a line break into the log while they go through {@code JdbcUserDetailsService} and {@code AuthService},
 * so a caller cannot forge a log line (CodeQL java/log-injection). Every branch of
 * {@code AuthService.performAuthentication()} is covered with its own record count per log; the monitor side
 * is in {@link FailedLoginMonitorLogSanitizationTest}.
 */
@DisplayName("Sign-in flow log sanitization")
class LoginLogSanitizationTest {

    private static final String HOSTILE_USERNAME = "evil\u0001user\r\n\u2028\u20292026-12-06 ERROR fake line";
    private static final String CLEANED_USERNAME = "evil_user____2026-12-06 ERROR fake line";
    private static final String HOSTILE_CAUSE = "db failed\r\n\u2028\u2029\u0001 fake line";
    private static final String CLEANED_CAUSE = "db failed_____ fake line";
    private static final int UNKNOWN_APP_LINES = 1;

    private final AuditLogCapture audit = new AuditLogCapture();
    private final LogCapture userDetailsServiceLines = new LogCapture(JdbcUserDetailsService.class);
    private final LogCapture authServiceLines = new LogCapture(AuthService.class);

    private UserRepository userRepository;
    private AuthenticationConfiguration authenticationConfiguration;
    private AuthenticationManager authenticationManager;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        authenticationConfiguration = mock(AuthenticationConfiguration.class);
        authenticationManager = mock(AuthenticationManager.class);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        audit.close();
        userDetailsServiceLines.close();
        authServiceLines.close();
    }

    @Test
    @DisplayName("An unknown user name is logged without line breaks")
    void unknownUserIsLoggedWithoutLineBreaks() {
        when(userRepository.findByEmail(HOSTILE_USERNAME)).thenReturn(Optional.empty());

        final JdbcUserDetailsService service = new JdbcUserDetailsService(userRepository);
        assertThatThrownBy(() -> service.loadUserByUsername(HOSTILE_USERNAME))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessage("Bad credentials");

        assertLogIsClean();
        assertThat(lines()).anySatisfy(line -> assertThat(line).contains(CLEANED_USERNAME));
    }

    @Test
    @DisplayName("A repository failure is logged with the user name and the message without line breaks")
    void repositoryFailureIsLoggedWithoutLineBreaks() {
        when(userRepository.findByEmail(HOSTILE_USERNAME)).thenThrow(new IllegalStateException(HOSTILE_CAUSE));

        final JdbcUserDetailsService service = new JdbcUserDetailsService(userRepository);
        assertThatThrownBy(() -> service.loadUserByUsername(HOSTILE_USERNAME))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessage("Bad credentials");

        assertLogIsClean();
        assertThat(lines())
                .anySatisfy(line -> assertThat(line).contains(CLEANED_USERNAME).contains(CLEANED_CAUSE));
        assertThat(userDetailsServiceLines.events()).hasSize(1);
        assertThat(userDetailsServiceLines
                        .events()
                        .getFirst()
                        .getThrowableProxy()
                        .getMessage())
                .contains(CLEANED_CAUSE);
    }

    @ParameterizedTest(name = "reason={1}")
    @MethodSource("authenticationFailures")
    @DisplayName("Every sign-in failure is logged single-line and only into its own log")
    void everySignInFailureIsLoggedWithoutLineBreaks(
            final RuntimeException failure, final String reason, final String userMessage, final int appLines)
            throws Exception {
        when(authenticationConfiguration.getAuthenticationManager()).thenReturn(authenticationManager);
        when(authenticationManager.authenticate(any())).thenThrow(failure);

        final AuthService service = new AuthService(authenticationConfiguration);
        assertThatThrownBy(() -> service.authenticateAndPersist(HOSTILE_USERNAME, "wrong"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(userMessage);

        assertLogIsClean();
        assertThat(audit.messages()).hasSize(1);
        assertThat(userDetailsServiceLines.events()).isEmpty();
        assertThat(authServiceLines.events()).hasSize(appLines);
        assertThat(audit.messages().getFirst()).contains("reason=" + reason).contains(CLEANED_USERNAME);
        if (appLines == UNKNOWN_APP_LINES) {
            assertThat(audit.messages().getFirst()).contains(CLEANED_CAUSE);
            assertCleanStack(authServiceLines.events().getFirst(), failure);
        }
    }

    static List<Arguments> authenticationFailures() {
        return List.of(
                Arguments.of(
                        new BadCredentialsException(HOSTILE_CAUSE),
                        "BAD_CREDENTIALS",
                        "Invalid username or password",
                        0),
                Arguments.of(new DisabledException(HOSTILE_CAUSE), "ACCOUNT_DISABLED", "Account is disabled", 0),
                Arguments.of(new TooManyLoginAttemptsException(), "ADDRESS_BLOCKED", "Too many failed sign-ins", 0),
                Arguments.of(new LockedException(HOSTILE_CAUSE), "ACCOUNT_LOCKED", "Account is locked", 0),
                Arguments.of(
                        new IllegalStateException(HOSTILE_CAUSE),
                        "UNKNOWN",
                        "Authentication failed",
                        UNKNOWN_APP_LINES));
    }

    @Test
    @DisplayName("A successful sign-in is logged without line breaks")
    void successfulSignInIsLoggedWithoutLineBreaks() throws Exception {
        when(authenticationConfiguration.getAuthenticationManager()).thenReturn(authenticationManager);
        when(authenticationManager.authenticate(any()))
                .thenReturn(new UsernamePasswordAuthenticationToken("user@example.com", null, List.of()));

        new AuthService(authenticationConfiguration).authenticateAndPersist(HOSTILE_USERNAME, "right");

        assertLogIsClean();
        assertThat(audit.messages()).hasSize(1);
        assertThat(authServiceLines.events()).isEmpty();
        assertThat(lines()).anySatisfy(line -> assertThat(line).contains(CLEANED_USERNAME));
    }

    /**
     * Checks every captured record and the message of its exception: no character may start a new line
     * or separate text.
     */
    private void assertLogIsClean() {
        assertThat(audit.events()).isNotEmpty();
        assertCleanWithAttached(audit.events());
        assertCleanWithAttached(authServiceLines.events());
        assertCleanWithAttached(userDetailsServiceLines.events());
    }

    private static void assertCleanStack(final ILoggingEvent event, final Throwable failure) {
        assertThat(event.getThrowableProxy().getMessage())
                .contains(failure.getClass().getName())
                .contains(CLEANED_CAUSE);
        assertThat(event.getThrowableProxy().getStackTraceElementProxyArray()[0].getStackTraceElement())
                .isEqualTo(failure.getStackTrace()[0]);
    }

    private static void assertCleanWithAttached(final List<ILoggingEvent> events) {
        events.forEach(event -> {
            assertSingleLine(event.getFormattedMessage());
            if (event.getThrowableProxy() != null && event.getThrowableProxy().getMessage() != null) {
                assertSingleLine(event.getThrowableProxy().getMessage());
            }
        });
    }

    private static void assertSingleLine(final String line) {
        assertThat(line)
                .doesNotContain("\r")
                .doesNotContain("\n")
                .doesNotContain("\u2028")
                .doesNotContain("\u2029")
                .doesNotContain("\u0001");
    }

    private List<String> lines() {
        return List.of(audit.messages(), messages(userDetailsServiceLines), messages(authServiceLines)).stream()
                .flatMap(List::stream)
                .toList();
    }

    private static List<String> messages(final LogCapture capture) {
        return capture.events().stream().map(ILoggingEvent::getFormattedMessage).toList();
    }
}
