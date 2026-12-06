package org.apolenkov.application.config.security;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import org.apolenkov.application.domain.constants.BusinessConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * Listener for HTTP session lifecycle events.
 * Logs session creation, destruction, and timeout events for security audit trail.
 *
 * <p>Provides visibility into:
 * <ul>
 *   <li>Session creation and destruction</li>
 *   <li>Automatic session timeout (security-relevant)</li>
 *   <li>Explicit logout vs timeout detection</li>
 *   <li>User session duration tracking</li>
 * </ul>
 *
 * <p>Session ids are never written to the logs: each line carries a short SHA-256
 * fingerprint of the id instead, enough to match the creation and end of one session.
 */
@Component
public class SessionEventListener implements HttpSessionListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionEventListener.class);
    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");

    private static final String SESSION_CREATED_TIME_ATTR = "sessionCreatedTime";
    private static final int SESSION_REF_BYTES = 6;

    /**
     * Handles the HTTP session creation event.
     * Stores the session creation time as an attribute for duration tracking purposes.
     * Logs the session fingerprint and maximum inactive interval to the application and audit logs.
     *
     * @param se the HttpSessionEvent containing the created session
     */
    @Override
    public void sessionCreated(final HttpSessionEvent se) {
        final HttpSession session = se.getSession();

        // Store creation time for duration tracking
        session.setAttribute(SESSION_CREATED_TIME_ATTR, Instant.now());

        final String sessionRef = sessionRef(session.getId());
        LOGGER.debug(
                "HTTP session created: session={}, maxInactiveInterval={}s",
                sessionRef,
                session.getMaxInactiveInterval());

        AUDIT_LOGGER.info(
                "Session created: session={}, maxInactiveInterval={}s", sessionRef, session.getMaxInactiveInterval());
    }

    /**
     * Handles the destruction of an HTTP session, logging session details and distinguishing
     * between timeout and explicit logout scenarios.
     *
     * <p>When a session is destroyed, this method:
     * <ul>
     *   <li>Takes the session fingerprint and authenticated user (if available)</li>
     *   <li>Calculates the total duration of the session</li>
     *   <li>Determines whether the session ended due to a timeout or explicit logout</li>
     *   <li>Logs the event to both audit and application logs with appropriate severity</li>
     * </ul>
     *
     * @param se the {@link HttpSessionEvent} containing the session that was destroyed
     */
    @Override
    public void sessionDestroyed(final HttpSessionEvent se) {
        final HttpSession session = se.getSession();
        final String sessionRef = sessionRef(session.getId());

        // Try to get authenticated user from session
        final String username = extractUsername(session);

        // Calculate session duration
        final String duration = calculateSessionDuration(session);

        // Determine if this was a timeout or explicit logout
        final boolean wasTimeout = isSessionTimeout(session);

        if (wasTimeout) {
            AUDIT_LOGGER.warn(
                    "Session timeout: session={}, user={}, duration={}",
                    sessionRef,
                    username != null ? username : "anonymous",
                    duration);
            LOGGER.info("Session timed out: session={}, user={}, duration={}", sessionRef, username, duration);
        } else {
            AUDIT_LOGGER.info(
                    "Session destroyed (logout): session={}, user={}, duration={}",
                    sessionRef,
                    username != null ? username : "anonymous",
                    duration);
            LOGGER.debug("Session destroyed: session={}, user={}, duration={}", sessionRef, username, duration);
        }
    }

    /**
     * Returns a short SHA-256 fingerprint of a session id for log correlation.
     *
     * @param sessionId the servlet session id
     * @return the first 12 hex characters of the SHA-256 hash of the id
     */
    static String sessionRef(final String sessionId) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, SESSION_REF_BYTES);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * Extracts authenticated username from session.
     *
     * @param session HTTP session
     * @return username or null if not authenticated
     */
    private String extractUsername(final HttpSession session) {
        try {
            final Object securityContextObj =
                    session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);

            if (securityContextObj instanceof SecurityContext securityContext) {
                final Authentication auth = securityContext.getAuthentication();
                if (auth != null && auth.isAuthenticated()) {
                    return auth.getName();
                }
            }
        } catch (RuntimeException e) {
            LOGGER.trace("Could not extract username from session", e);
        }
        return null;
    }

    /**
     * Calculates session duration from creation to destruction.
     *
     * @param session HTTP session
     * @return formatted duration string (e.g., "5m 30s")
     */
    private String calculateSessionDuration(final HttpSession session) {
        try {
            final Object createdTimeObj = session.getAttribute(SESSION_CREATED_TIME_ATTR);
            if (createdTimeObj instanceof Instant createdTime) {
                final Duration duration = Duration.between(createdTime, Instant.now());
                return formatDuration(duration);
            }
        } catch (RuntimeException e) {
            LOGGER.trace("Could not calculate session duration", e);
        }
        return "unknown";
    }

    /**
     * Formats duration in human-readable format.
     *
     * @param duration duration to format
     * @return formatted string (e.g., "5m 30s", "2h 15m")
     */
    private String formatDuration(final Duration duration) {
        final long seconds = duration.getSeconds();

        if (seconds < BusinessConstants.MINUTE_SECONDS) {
            return seconds + "s";
        } else if (seconds < BusinessConstants.HOUR_SECONDS) {
            final long minutes = seconds / BusinessConstants.MINUTE_SECONDS;
            final long remainingSeconds = seconds % BusinessConstants.MINUTE_SECONDS;
            return String.format("%dm %ds", minutes, remainingSeconds);
        } else {
            final long hours = seconds / BusinessConstants.HOUR_SECONDS;
            final long remainingMinutes = seconds % BusinessConstants.HOUR_SECONDS / BusinessConstants.MINUTE_SECONDS;
            return String.format("%dh %dm", hours, remainingMinutes);
        }
    }

    /**
     * Determines if session destruction was due to timeout.
     * Uses heuristic: if session is being destroyed very close to maxInactiveInterval,
     * it's likely a timeout rather than explicit logout.
     *
     * @param session HTTP session
     * @return true if session timed out, false if explicitly logged out
     */
    private boolean isSessionTimeout(final HttpSession session) {
        try {
            final Object createdTimeObj = session.getAttribute(SESSION_CREATED_TIME_ATTR);
            if (createdTimeObj instanceof Instant createdTime) {
                final Duration actualDuration = Duration.between(createdTime, Instant.now());
                final long maxInactiveSeconds = session.getMaxInactiveInterval();

                // If session lived close to max inactive time (within 5 seconds), consider it timeout
                final long difference = Math.abs(actualDuration.getSeconds() - maxInactiveSeconds);
                return difference < 5;
            }
        } catch (RuntimeException e) {
            LOGGER.trace("Could not determine timeout status", e);
        }

        // Default to false (assume explicit logout)
        return false;
    }
}
