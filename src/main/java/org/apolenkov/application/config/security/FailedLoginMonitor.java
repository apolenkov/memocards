package org.apolenkov.application.config.security;

import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * AOP aspect for advanced security audit and suspicious activity detection.
 * Monitors authentication failures, detects brute-force attempts, and tracks security events.
 *
 * <p>Features:
 * <ul>
 *   <li>Multiple failed login attempts detection (rate limiting)</li>
 *   <li>IP address tracking for security audit</li>
 *   <li>Brute-force attack detection</li>
 *   <li>Suspicious activity alerting</li>
 * </ul>
 *
 * <p>Part of comprehensive security monitoring (OWASP A07:2021 compliance).
 */
@Aspect
@Component
public class SecurityAuditAspect {

    private static final Logger LOGGER = LoggerFactory.getLogger(SecurityAuditAspect.class);
    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");
    private static final Logger SECURITY_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.security");

    private static final String UNKNOWN_VALUE = "unknown";

    /**
     * Tracks failed login attempts per IP address.
     * Key: IP address, Value: FailedAttemptTracker
     */
    private final Map<String, FailedAttemptTracker> failedLoginAttempts = new ConcurrentHashMap<>();

    @Value("${app.security.max-failed-attempts:5}")
    private int maxFailedAttempts;

    @Value("${app.security.failed-attempts-window-minutes:15}")
    private int failedAttemptsWindowMinutes;

    /**
     * Intercepts authentication failures to detect brute-force attacks.
     * Logs IP address, tracks failure count, and alerts on suspicious activity.
     *
     * @param joinPoint the intercepted authentication method
     * @param exception the exception thrown during authentication
     */
    @AfterThrowing(
            pointcut = "execution(* org.apolenkov.application.service.auth.AuthService.authenticateAndPersist(..))",
            throwing = "exception")
    public void logAuthenticationFailure(final JoinPoint joinPoint, final Exception exception) {
        final Object[] args = joinPoint.getArgs();
        if (args.length < 1) {
            return;
        }

        final String username = String.valueOf(args[0]);
        final String ipAddress = getClientIpAddress();
        final String userAgent = getUserAgent();

        // Track failed attempt
        final Instant now = Instant.now();
        final FailedAttemptTracker tracker = failedLoginAttempts.computeIfAbsent(
                ipAddress, k -> new FailedAttemptTracker(now, Duration.ofMinutes(failedAttemptsWindowMinutes)));
        final int attemptCount = tracker.recordFailure(now);

        // Log with IP address for security audit
        AUDIT_LOGGER.warn(
                "Failed login attempt: username={}, ip={}, attemptNumber={}, reason={}",
                username,
                ipAddress,
                attemptCount,
                exception.getClass().getSimpleName());

        LOGGER.warn("Authentication failure: ip={}, attempts={}, userAgent={}", ipAddress, attemptCount, userAgent);

        // One alert per window, when the count reaches the limit
        if (attemptCount == maxFailedAttempts) {
            alertSuspiciousActivity(username, ipAddress, attemptCount, userAgent);
        }
    }

    /**
     * Alerts security team about suspicious activity.
     *
     * @param username attempted username
     * @param ipAddress source IP address
     * @param attemptCount number of failed attempts
     * @param userAgent user agent string
     */
    private void alertSuspiciousActivity(
            final String username, final String ipAddress, final int attemptCount, final String userAgent) {

        SECURITY_LOGGER.error(
                "SECURITY ALERT: Potential brute-force attack detected! "
                        + "username={}, ip={}, failedAttempts={}, userAgent={}",
                username,
                ipAddress,
                attemptCount,
                userAgent);

        AUDIT_LOGGER.error(
                "SECURITY ALERT: Brute-force detected: username={}, ip={}, attempts={}",
                username,
                ipAddress,
                attemptCount);

        // Future enhancements for consideration:
        // - Email/Slack notifications to security team
        // - Temporary IP blocking (requires rate limiter integration)
        // - SIEM alert triggering
    }

    /**
     * Extracts client IP address from current HTTP request.
     *
     * @return client IP address or "unknown" if not available
     */
    private String getClientIpAddress() {
        try {
            final VaadinServletRequest vaadinRequest = (VaadinServletRequest) VaadinService.getCurrentRequest();
            if (vaadinRequest != null) {
                final HttpServletRequest request = vaadinRequest.getHttpServletRequest();

                // The servlet container resolves X-Forwarded-For from trusted proxies only
                // (server.forward-headers-strategy=native), so a client cannot spoof its address here.
                return request.getRemoteAddr();
            }
        } catch (RuntimeException e) {
            LOGGER.trace("Could not extract client IP address", e);
        }
        return UNKNOWN_VALUE;
    }

    /**
     * Extracts User-Agent header from current HTTP request.
     *
     * @return user agent string or "unknown" if not available
     */
    private String getUserAgent() {
        try {
            final VaadinServletRequest vaadinRequest = (VaadinServletRequest) VaadinService.getCurrentRequest();
            if (vaadinRequest != null) {
                final HttpServletRequest request = vaadinRequest.getHttpServletRequest();
                final String userAgent = request.getHeader("User-Agent");
                return userAgent != null ? userAgent : UNKNOWN_VALUE;
            }
        } catch (RuntimeException e) {
            LOGGER.trace("Could not extract user agent", e);
        }
        return UNKNOWN_VALUE;
    }

    /**
     * Periodically cleans up old failed attempt trackers.
     * Runs every hour to prevent memory leaks from accumulating failed attempts.
     */
    @Scheduled(fixedRate = 3600000) // 1 hour
    public void cleanupOldAttempts() {
        final Instant cutoff = Instant.now().minusSeconds(failedAttemptsWindowMinutes * 60L);

        int removedCount = 0;
        for (final String address : failedLoginAttempts.keySet()) {
            // Atomic per key: a failure recorded meanwhile keeps the tracker
            final FailedAttemptTracker left = failedLoginAttempts.computeIfPresent(
                    address, (key, tracker) -> tracker.isOlderThan(cutoff) ? null : tracker);
            if (left == null) {
                removedCount++;
            }
        }

        if (removedCount > 0) {
            LOGGER.debug("Cleaned up {} old failed login attempt trackers", removedCount);
        }
    }

    /**
     * Counts failed sign-ins from one address in a fixed window that starts at the first failure.
     * A failure after the window has passed starts a new window with a count of one.
     */
    static final class FailedAttemptTracker {
        private final Duration window;
        private final AtomicReference<State> state;

        /**
         * Creates a tracker with an empty window.
         *
         * @param now time of the first failure
         * @param windowLength length of the counting window
         */
        FailedAttemptTracker(final Instant now, final Duration windowLength) {
            this.window = windowLength;
            this.state = new AtomicReference<>(new State(now, now, 0));
        }

        /**
         * Records a failure and returns the count in the current window.
         *
         * @param now time of the failure
         * @return failures in the current window, including this one
         */
        int recordFailure(final Instant now) {
            return state.updateAndGet(
                            current -> now.isAfter(current.windowStart().plus(window))
                                    ? new State(now, now, 1)
                                    : new State(current.windowStart(), now, current.count() + 1))
                    .count();
        }

        /**
         * Checks if the last failure happened before the cutoff.
         *
         * @param cutoff cutoff time
         * @return true if the last failure was before cutoff
         */
        boolean isOlderThan(final Instant cutoff) {
            return state.get().lastAttempt().isBefore(cutoff);
        }

        private record State(Instant windowStart, Instant lastAttempt, int count) {}
    }
}
