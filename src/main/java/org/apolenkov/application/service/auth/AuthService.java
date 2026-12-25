package org.apolenkov.application.service.auth;

import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.apolenkov.application.config.logging.LogText;
import org.apolenkov.application.config.security.TooManyLoginAttemptsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Service for authentication operations.
 * Handles user authentication and session persistence for Vaadin applications.
 */
@Service
public class AuthService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuthService.class);
    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");

    private final AuthenticationConfiguration authenticationConfiguration;

    /**
     * Creates a new AuthService with authentication configuration.
     *
     * @param authConfig Spring Security authentication configuration
     */
    public AuthService(final AuthenticationConfiguration authConfig) {
        this.authenticationConfiguration = authConfig;
    }

    /**
     * Authenticates user and persists authentication session.
     * Performs user authentication using Spring Security's authentication manager
     * and persists authentication context to HTTP session for subsequent requests.
     *
     * <p>Failed authentication attempts are automatically logged in performAuthentication()
     * with detailed reason codes for security audit trail (OWASP compliance).
     *
     * @param username email address of user to authenticate
     * @param rawPassword plain text password for authentication
     * @throws IllegalArgumentException if authentication fails due to invalid credentials or invalid parameters
     */
    public void authenticateAndPersist(final String username, final String rawPassword) {
        validateCredentials(username, rawPassword);

        LOGGER.debug("Attempting authentication");

        // performAuthentication() handles detailed audit logging for failures
        final Authentication auth = performAuthentication(username, rawPassword);
        persistAuthenticationContext(auth);

        AUDIT_LOGGER.info("User logged in successfully: {}", LogText.clean(username));
    }

    /**
     * Validates authentication credentials.
     *
     * @param username the username to validate
     * @param rawPassword the password to validate
     * @throws IllegalArgumentException if credentials are invalid
     */
    private void validateCredentials(final String username, final String rawPassword) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username cannot be null or empty");
        }
        if (rawPassword == null) {
            throw new IllegalArgumentException("Password cannot be null");
        }
    }

    /**
     * Performs authentication using Spring Security.
     * Handles different authentication failure scenarios with detailed audit logging.
     * FailedLoginMonitor counts the failure by client address from the authentication failure event.
     *
     * @param username the username
     * @param rawPassword the password
     * @return authenticated Authentication object
     * @throws IllegalArgumentException if authentication fails
     */
    @SuppressWarnings("squid:S2139") // False positive: logging before rethrow required for OWASP security audit
    private Authentication performAuthentication(final String username, final String rawPassword) {
        final UsernamePasswordAuthenticationToken authRequest =
                new UsernamePasswordAuthenticationToken(username, rawPassword);
        // The exception is never passed to a logger: logback prints its raw message and stack even when the pattern
        // does not ask for them. The full stack stays the cause of the rethrown IllegalArgumentException.
        try {
            return authenticationConfiguration.getAuthenticationManager().authenticate(authRequest);
        } catch (BadCredentialsException e) {
            AUDIT_LOGGER.warn("Failed login attempt: username={}, reason=BAD_CREDENTIALS", LogText.clean(username));
            throw new IllegalArgumentException("Invalid username or password", e);
        } catch (DisabledException e) {
            AUDIT_LOGGER.warn("Failed login attempt: username={}, reason=ACCOUNT_DISABLED", LogText.clean(username));
            throw new IllegalArgumentException("Account is disabled", e);
        } catch (TooManyLoginAttemptsException e) {
            AUDIT_LOGGER.warn("Failed login attempt: username={}, reason=ADDRESS_BLOCKED", LogText.clean(username));
            throw new IllegalArgumentException("Too many failed sign-ins", e);
        } catch (LockedException e) {
            AUDIT_LOGGER.warn("Failed login attempt: username={}, reason=ACCOUNT_LOCKED", LogText.clean(username));
            throw new IllegalArgumentException("Account is locked", e);
        } catch (Exception e) {
            AUDIT_LOGGER.warn(
                    "Failed login attempt: username={}, reason=UNKNOWN, error={}",
                    LogText.clean(username),
                    LogText.clean(e.getMessage()));
            LOGGER.error(
                    "Unexpected error during authentication: {}: {}",
                    e.getClass().getName(),
                    LogText.clean(e.getMessage()));
            throw new IllegalArgumentException("Authentication failed", e);
        }
    }

    /**
     * Persists authentication context to HTTP session.
     * An existing session gets a new id first, so a session id known before sign-in
     * cannot be used after it (session fixation). The session itself is kept, because
     * it holds the Vaadin state of the open UI.
     *
     * @param auth the authenticated Authentication object
     */
    private void persistAuthenticationContext(final Authentication auth) {
        final SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);

        final Optional<HttpExchange> exchange = currentExchange();
        if (exchange.isEmpty()) {
            LOGGER.debug("No HTTP request, authentication is not saved to a session");
            return;
        }

        final HttpServletRequest request = exchange.get().request();
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        new HttpSessionSecurityContextRepository()
                .saveContext(context, request, exchange.get().response());
    }

    /**
     * Finds the HTTP request and response being handled: the Spring request context first,
     * then the Vaadin request, as {@code FailedLoginMonitor} does.
     *
     * @return the current request and response, or empty outside a request
     */
    private static Optional<HttpExchange> currentExchange() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            final HttpServletResponse response = attributes.getResponse();
            if (response != null) {
                return Optional.of(new HttpExchange(attributes.getRequest(), response));
            }
        }
        if (VaadinService.getCurrentRequest() instanceof VaadinServletRequest vaadinRequest
                && VaadinService.getCurrentResponse() instanceof VaadinServletResponse vaadinResponse) {
            return Optional.of(
                    new HttpExchange(vaadinRequest.getHttpServletRequest(), vaadinResponse.getHttpServletResponse()));
        }
        return Optional.empty();
    }

    /**
     * The HTTP request and response of the sign-in.
     *
     * @param request the current request
     * @param response the response to the current request
     */
    private record HttpExchange(HttpServletRequest request, HttpServletResponse response) {}
}
