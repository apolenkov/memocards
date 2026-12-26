package org.apolenkov.application.config.security;

import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.apolenkov.application.config.logging.LogText;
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

    /** Bytes of an IPv6 address that name the network of a client: a client usually owns a whole /64. */
    private static final int IPV6_NETWORK_BYTES = 8;

    /**
     * Tracks failed login attempts per client.
     * Key: IPv4 address or IPv6 /64 network (see {@link #clientKey}), Value: FailedAttemptTracker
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

        // A refused sign-in publishes no failure event (Spring maps events by the exact exception class),
        // so it never reaches this method and is not counted: see logRefusal for its audit line
        final Instant now = Instant.now();
        // Get-or-create and record under the map's lock for this key, so the cleanup
        // cannot remove the tracker between the two steps and lose this failure
        final AtomicInteger recorded = new AtomicInteger();
        failedLoginAttempts.compute(clientKey(ipAddress), (key, existing) -> {
            final FailedAttemptTracker tracker = existing != null ? existing : newTracker(now);
            recorded.set(tracker.recordFailure(now));
            return tracker;
        });
        final int attemptCount = recorded.get();

        // Every user-controlled value (username, ip, userAgent) goes through LogText.clean right before
        // writing, so a request cannot forge log lines (CodeQL java/log-injection).
        final String loggedUsername = LogText.clean(username);
        final String loggedAddress = LogText.clean(ipAddress);
        final String loggedUserAgent = LogText.clean(userAgent);
        final String reason = event.getException().getClass().getSimpleName();
        AUDIT_LOGGER.warn(
                "Failed login attempt: username={}, ip={}, attemptNumber={}, reason={}",
                loggedUsername,
                loggedAddress,
                attemptCount,
                reason);

        LOGGER.warn(
                "Authentication failure: ip={}, attempts={}, userAgent={}",
                loggedAddress,
                attemptCount,
                loggedUserAgent);

        // One alert per window, when the count reaches the limit
        if (attemptCount == maxFailedAttempts) {
            alertSuspiciousActivity(username, ipAddress, attemptCount, userAgent);
        }
    }

    /**
     * Returns the address of the client of the current request.
     *
     * @return the client address, or empty outside a request
     */
    public Optional<String> currentClientAddress() {
        return currentRequest().map(HttpServletRequest::getRemoteAddr);
    }

    /**
     * Reserves a sign-in attempt for a client, unless the failures of the window plus the sign-ins
     * being checked right now already reach the limit. Counting the sign-ins in progress stops a burst of
     * parallel requests from all passing the check before the first failure is recorded.
     * Every successful reservation must be released with {@link #finishAttempt}.
     *
     * @param address client address
     * @return true if the sign-in may go on, false if it must be refused
     */
    public boolean tryStartAttempt(final String address) {
        final Instant now = Instant.now();
        final AtomicBoolean started = new AtomicBoolean();
        failedLoginAttempts.compute(clientKey(address), (key, existing) -> {
            final FailedAttemptTracker tracker = existing != null ? existing : newTracker(now);
            started.set(tracker.tryStart(now, maxFailedAttempts));
            return tracker;
        });
        return started.get();
    }

    /**
     * Releases a reservation made by {@link #tryStartAttempt}. A client with no failures and no
     * sign-in in progress is forgotten, so successful sign-ins leave nothing behind.
     *
     * @param address client address
     */
    public void finishAttempt(final String address) {
        failedLoginAttempts.computeIfPresent(clientKey(address), (key, tracker) -> {
            tracker.finish();
            return tracker.isIdle() ? null : tracker;
        });
    }

    /**
     * Writes the audit line of a sign-in that was refused because the address is blocked.
     *
     * @param username the user name that was tried
     * @param address client address
     */
    public void logRefusal(final String username, final String address) {
        final String loggedUsername = LogText.clean(username);
        final String loggedAddress = LogText.clean(address);
        AUDIT_LOGGER.warn("Sign-in refused, address is blocked: username={}, ip={}", loggedUsername, loggedAddress);
    }

    /**
     * Tells whether an address has used up its failed sign-ins in the current window.
     * The address is blocked until the window that began with its first failure ends.
     *
     * @param address client address
     * @return true if the address reached the limit and its window has not ended
     */
    public boolean isBlocked(final String address) {
        final FailedAttemptTracker tracker = failedLoginAttempts.get(clientKey(address));
        return tracker != null && tracker.isAtLimit(Instant.now(), maxFailedAttempts);
    }

    /**
     * Returns the failures counted for an address in its last window.
     *
     * @param address client address
     * @return failures in the last window, zero if none were recorded
     */
    int failedAttemptsFrom(final String address) {
        final FailedAttemptTracker tracker = failedLoginAttempts.get(clientKey(address));
        return tracker == null ? 0 : tracker.count();
    }

    /**
     * Names the client that an address belongs to: an IPv4 address stands for itself, an IPv6 address for
     * its /64 network, because one client usually owns the whole network and could otherwise change the
     * address for every attempt. An IPv4-mapped IPv6 address counts as the IPv4 address.
     *
     * @param address client address as the servlet container gives it
     * @return the key under which failures are counted
     */
    static String clientKey(final String address) {
        if (address == null || address.indexOf(':') < 0) {
            return address;
        }
        final int zone = address.indexOf('%');
        final String literal = zone < 0 ? address : address.substring(0, zone);
        // InetAddress.getByName looks up any text it does not take for an IPv6 literal in DNS, and the
        // address may come from a proxy header, so only text that it takes for such a literal is parsed
        if (!isIpv6Literal(literal)) {
            return address;
        }
        try {
            final InetAddress parsed = InetAddress.getByName(literal);
            if (parsed instanceof Inet6Address) {
                return HexFormat.of().formatHex(parsed.getAddress(), 0, IPV6_NETWORK_BYTES) + "/64";
            }
            return parsed.getHostAddress();
        } catch (UnknownHostException e) {
            return address;
        }
    }

    /**
     * Tells whether a text is written as an IPv6 address, the only form that {@code InetAddress.getByName} parses
     * without a name lookup: it has a colon, starts with a hexadecimal digit or a colon, and holds nothing but
     * hexadecimal digits, colons and dots.
     *
     * @param text client address without a zone suffix
     * @return true if parsing the text cannot reach DNS
     */
    static boolean isIpv6Literal(final String text) {
        return !text.isEmpty()
                && text.indexOf(':') >= 0
                && (text.charAt(0) == ':' || isHexDigit(text.charAt(0)))
                && text.chars().allMatch(FailedLoginMonitor::isAddressCharacter);
    }

    private static boolean isHexDigit(final int character) {
        return character >= '0' && character <= '9'
                || character >= 'a' && character <= 'f'
                || character >= 'A' && character <= 'F';
    }

    private static boolean isAddressCharacter(final int character) {
        return character == ':' || character == '.' || isHexDigit(character);
    }

    private FailedAttemptTracker newTracker(final Instant now) {
        return new FailedAttemptTracker(now, Duration.ofMinutes(failedAttemptsWindowMinutes));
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

        // Cleaning happens on the value itself in LogText.clean (a replaceAll CodeQL accepts),
        // applied here to every request value before it is written.
        final String loggedUsername = LogText.clean(username);
        final String loggedAddress = LogText.clean(ipAddress);
        final String loggedUserAgent = LogText.clean(userAgent);
        SECURITY_LOGGER.error(
                "SECURITY ALERT: Potential brute-force attack detected! "
                        + "username={}, ip={}, failedAttempts={}, userAgent={}",
                loggedUsername,
                loggedAddress,
                attemptCount,
                loggedUserAgent);

        AUDIT_LOGGER.error(
                "SECURITY ALERT: Brute-force detected: username={}, ip={}, attempts={}",
                loggedUsername,
                loggedAddress,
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
            this.state = new AtomicReference<>(new State(now, now, 0, 0));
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
                                    ? new State(now, now, 1, current.inProgress())
                                    : new State(current.windowStart(), now, current.count() + 1, current.inProgress()))
                    .count();
        }

        /**
         * Reserves a sign-in unless the failures of the open window plus the sign-ins in progress reach the limit.
         *
         * @param now current time
         * @param limit failures that block the client
         * @return true if the sign-in was reserved
         */
        boolean tryStart(final Instant now, final int limit) {
            final AtomicBoolean reserved = new AtomicBoolean();
            // The function may run again if another thread changes the state first; the last run is the one that counts
            state.updateAndGet(current -> {
                final int counted = now.isAfter(current.windowStart().plus(window)) ? 0 : current.count();
                final boolean allowed = counted + current.inProgress() < limit;
                reserved.set(allowed);
                return allowed
                        ? new State(
                                current.windowStart(), current.lastAttempt(), current.count(), current.inProgress() + 1)
                        : current;
            });
            return reserved.get();
        }

        /** Releases one reservation made by {@link #tryStart}. */
        void finish() {
            state.updateAndGet(current -> new State(
                    current.windowStart(),
                    current.lastAttempt(),
                    current.count(),
                    Math.max(0, current.inProgress() - 1)));
        }

        /**
         * Tells whether the tracker holds nothing: no failure and no sign-in in progress.
         *
         * @return true if it can be forgotten
         */
        boolean isIdle() {
            final State current = state.get();
            return current.count() == 0 && current.inProgress() == 0;
        }

        /**
         * Checks if the last failure happened before the cutoff.
         *
         * @param cutoff cutoff time
         * @return true if the last failure was before cutoff
         */
        boolean isOlderThan(final Instant cutoff) {
            final State current = state.get();
            return current.inProgress() == 0 && current.lastAttempt().isBefore(cutoff);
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

        private record State(Instant windowStart, Instant lastAttempt, int count, int inProgress) {}
    }
}
