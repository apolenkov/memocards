package org.apolenkov.application.config.security;

import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Counts failed sign-ins per client address, raises the brute-force alert and tells when an address is blocked.
 *
 * <p>It listens to Spring Security's authentication failure events, so it sees both ways to sign in:
 * the login page, which calls {@code AuthService}, and a direct {@code POST /login} handled by form login.
 */
@Component
public class FailedLoginMonitor {

    private static final Logger LOGGER = LoggerFactory.getLogger(FailedLoginMonitor.class);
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
     * Records a failed sign-in, logs it with the client address and alerts once per window
     * when the count reaches the limit.
     *
     * @param event the failure event published by the authentication manager
     */
    @EventListener
    public void onAuthenticationFailure(final AbstractAuthenticationFailureEvent event) {
        final String username = event.getAuthentication().getName();
        final Optional<HttpServletRequest> request = currentRequest();
        final String ipAddress = request.map(HttpServletRequest::getRemoteAddr).orElse(UNKNOWN_VALUE);
        final String userAgent =
                request.map(current -> current.getHeader("User-Agent")).orElse(UNKNOWN_VALUE);

        // A refused sign-in is not a new failure: it must not extend the count of a blocked address
        if (event.getException() instanceof TooManyLoginAttemptsException) {
            AUDIT_LOGGER.warn("Sign-in refused, address is blocked: username={}, ip={}", username, ipAddress);
            return;
        }

        final Instant now = Instant.now();
        // Get-or-create and record under the map's lock for this key, so the cleanup
        // cannot remove the tracker between the two steps and lose this failure
        final AtomicInteger recorded = new AtomicInteger();
        failedLoginAttempts.compute(ipAddress, (key, existing) -> {
            final FailedAttemptTracker tracker = existing != null
                    ? existing
                    : new FailedAttemptTracker(now, Duration.ofMinutes(failedAttemptsWindowMinutes));
            recorded.set(tracker.recordFailure(now));
            return tracker;
        });
        final int attemptCount = recorded.get();

        AUDIT_LOGGER.warn(
                "Failed login attempt: username={}, ip={}, attemptNumber={}, reason={}",
                username,
                ipAddress,
                attemptCount,
                event.getException().getClass().getSimpleName());

        LOGGER.warn("Authentication failure: ip={}, attempts={}, userAgent={}", ipAddress, attemptCount, userAgent);

        // One alert per window, when the count reaches the limit
        if (attemptCount == maxFailedAttempts) {
            alertSuspiciousActivity(username, ipAddress, attemptCount, userAgent);
        }
    }

    /**
     * Tells whether the client of the current request has used up its failed sign-ins in the current window.
     *
     * @return true if the sign-in must be refused
     */
    public boolean isCurrentClientBlocked() {
        return currentRequest()
                .map(HttpServletRequest::getRemoteAddr)
                .map(this::isBlocked)
                .orElse(false);
    }

    /**
     * Tells whether an address has used up its failed sign-ins in the current window.
     * The address is blocked until the window that began with its first failure ends.
     *
     * @param address client address
     * @return true if the address reached the limit and its window has not ended
     */
    public boolean isBlocked(final String address) {
        final FailedAttemptTracker tracker = failedLoginAttempts.get(address);
        return tracker != null && tracker.isAtLimit(Instant.now(), maxFailedAttempts);
    }

    /**
     * Returns the failures counted for an address in its last window.
     *
     * @param address client address
     * @return failures in the last window, zero if none were recorded
     */
    int failedAttemptsFrom(final String address) {
        final FailedAttemptTracker tracker = failedLoginAttempts.get(address);
        return tracker == null ? 0 : tracker.count();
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
        // - SIEM alert triggering
    }

    /**
     * Finds the HTTP request being handled. The servlet container has already resolved
     * {@code X-Forwarded-For} from trusted proxies only (server.forward-headers-strategy=native),
     * so {@code getRemoteAddr()} is the client address and a client cannot spoof it.
     *
     * @return the current request, or empty outside a request
     */
    private static Optional<HttpServletRequest> currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return Optional.of(attributes.getRequest());
        }
        if (VaadinService.getCurrentRequest() instanceof VaadinServletRequest vaadinRequest) {
            return Optional.of(vaadinRequest.getHttpServletRequest());
        }
        return Optional.empty();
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

        /**
         * Tells whether the limit is reached in a window that has not ended.
         *
         * @param now current time
         * @param limit failures that block the address
         * @return true if the count reached the limit and the window is still open
         */
        boolean isAtLimit(final Instant now, final int limit) {
            final State current = state.get();
            return current.count() >= limit
                    && !now.isAfter(current.windowStart().plus(window));
        }

        /**
         * Returns the count of the last window.
         *
         * @return failures in the last window
         */
        int count() {
            return state.get().count();
        }

        private record State(Instant windowStart, Instant lastAttempt, int count) {}
    }
}
