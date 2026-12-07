package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Checks the reservation of sign-in attempts and the key under which a client address is counted.
 */
@DisplayName("FailedLoginMonitor reservations and client keys")
class FailedLoginMonitorReservationTest {

    private static final int LIMIT = 5;

    // Documentation addresses (RFC 5737 for IPv4, RFC 3849 for IPv6)
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String CLIENT = "192.0.2.20";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String MAPPED_CLIENT = "::ffff:192.0.2.20";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String NETWORK_ADDRESS = "2001:db8:1:2:aaaa:bbbb:cccc:dddd";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String SAME_NETWORK_ADDRESS = "2001:db8:1:2:1111:2222:3333:4444";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String OTHER_NETWORK_ADDRESS = "2001:db8:1:3::1";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String LINK_LOCAL = "fe80::1";

    private FailedLoginMonitor monitor;

    @BeforeEach
    void setUp() {
        monitor = new FailedLoginMonitor();
        ReflectionTestUtils.setField(monitor, "maxFailedAttempts", LIMIT);
        ReflectionTestUtils.setField(monitor, "failedAttemptsWindowMinutes", 15);
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("Reserves sign-ins up to the limit, then refuses")
    void reservesUpToTheLimitThenRefuses() {
        for (int attempt = 0; attempt < LIMIT; attempt++) {
            assertThat(monitor.tryStartAttempt(CLIENT)).isTrue();
        }

        assertThat(monitor.tryStartAttempt(CLIENT)).isFalse();
    }

    @Test
    @DisplayName("A released reservation lets another sign-in start")
    void releasedReservationAllowsAnotherAttempt() {
        for (int attempt = 0; attempt < LIMIT; attempt++) {
            monitor.tryStartAttempt(CLIENT);
        }

        monitor.finishAttempt(CLIENT);

        assertThat(monitor.tryStartAttempt(CLIENT)).isTrue();
    }

    @Test
    @DisplayName("Failures and sign-ins in progress share one limit")
    void failuresAndAttemptsInProgressShareTheLimit() {
        recordFailures(CLIENT, 3);

        assertThat(monitor.tryStartAttempt(CLIENT)).isTrue();
        assertThat(monitor.tryStartAttempt(CLIENT)).isTrue();
        assertThat(monitor.tryStartAttempt(CLIENT)).isFalse();
    }

    @Test
    @DisplayName("A client with no failures and nothing in progress is forgotten")
    void clientWithNothingLeftIsForgotten() {
        monitor.tryStartAttempt(CLIENT);
        monitor.finishAttempt(CLIENT);

        final Map<?, ?> trackers = (Map<?, ?>) ReflectionTestUtils.getField(monitor, "failedLoginAttempts");
        assertThat(trackers).isEmpty();
    }

    @Test
    @DisplayName("A client with failures is kept after its sign-in ends")
    void clientWithFailuresIsKept() {
        recordFailures(CLIENT, 2);
        monitor.tryStartAttempt(CLIENT);
        monitor.finishAttempt(CLIENT);

        assertThat(monitor.failedAttemptsFrom(CLIENT)).isEqualTo(2);
    }

    @Test
    @DisplayName("IPv6 addresses of one /64 network share the count, another network does not")
    void ipv6AddressesOfOneNetworkShareTheCount() {
        for (int attempt = 0; attempt < LIMIT; attempt++) {
            final String address = attempt % 2 == 0 ? NETWORK_ADDRESS : SAME_NETWORK_ADDRESS;
            assertThat(monitor.tryStartAttempt(address)).isTrue();
        }

        assertThat(monitor.tryStartAttempt(NETWORK_ADDRESS)).isFalse();
        assertThat(monitor.tryStartAttempt(SAME_NETWORK_ADDRESS)).isFalse();
        assertThat(monitor.tryStartAttempt(OTHER_NETWORK_ADDRESS)).isTrue();
    }

    @Test
    @DisplayName("Failures from IPv6 addresses of one network are added up")
    void failuresFromOneIpv6NetworkAreAddedUp() {
        recordFailures(NETWORK_ADDRESS, 2);
        recordFailures(SAME_NETWORK_ADDRESS, 3);

        assertThat(monitor.isBlocked(NETWORK_ADDRESS)).isTrue();
        assertThat(monitor.isBlocked(OTHER_NETWORK_ADDRESS)).isFalse();
    }

    @Test
    @DisplayName("Client keys: IPv4 as it is, IPv6 as its /64 network, mapped IPv4 as IPv4")
    void clientKeys() {
        assertThat(FailedLoginMonitor.clientKey(CLIENT)).isEqualTo(CLIENT);
        assertThat(FailedLoginMonitor.clientKey("unknown")).isEqualTo("unknown");
        assertThat(FailedLoginMonitor.clientKey(MAPPED_CLIENT)).isEqualTo(CLIENT);
        assertThat(FailedLoginMonitor.clientKey(NETWORK_ADDRESS)).isEqualTo("20010db800010002/64");
        assertThat(FailedLoginMonitor.clientKey(SAME_NETWORK_ADDRESS)).isEqualTo("20010db800010002/64");
        assertThat(FailedLoginMonitor.clientKey(OTHER_NETWORK_ADDRESS)).isEqualTo("20010db800010003/64");
        assertThat(FailedLoginMonitor.clientKey(LINK_LOCAL + "%eth0"))
                .isEqualTo(FailedLoginMonitor.clientKey(LINK_LOCAL));
        assertThat(FailedLoginMonitor.clientKey("not:an:address")).isEqualTo("not:an:address");
        // Text that is not an address is kept as it is
        assertThat(FailedLoginMonitor.clientKey("cafe:babe:host.example")).isEqualTo("cafe:babe:host.example");
        assertThat(FailedLoginMonitor.clientKey("cafe.babe%eth:0")).isEqualTo("cafe.babe%eth:0");
        assertThat(FailedLoginMonitor.clientKey(".:1")).isEqualTo(".:1");
        assertThat(FailedLoginMonitor.clientKey("%eth0:1")).isEqualTo("%eth0:1");
    }

    @Test
    @DisplayName("Only text written as an IPv6 address is parsed, so a client address never reaches DNS")
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    void onlyIpv6LiteralsAreParsed() {
        assertThat(FailedLoginMonitor.isIpv6Literal("2001:db8::1")).isTrue();
        assertThat(FailedLoginMonitor.isIpv6Literal("::1")).isTrue();
        assertThat(FailedLoginMonitor.isIpv6Literal("::ffff:192.0.2.1")).isTrue();
        assertThat(FailedLoginMonitor.isIpv6Literal("192.0.2.1")).isFalse();
        assertThat(FailedLoginMonitor.isIpv6Literal("not:an:address")).isFalse();
        assertThat(FailedLoginMonitor.isIpv6Literal("cafe:babe:host.example")).isFalse();
        assertThat(FailedLoginMonitor.isIpv6Literal(".:1")).isFalse();
        assertThat(FailedLoginMonitor.isIpv6Literal("cafe.babe")).isFalse();
        assertThat(FailedLoginMonitor.isIpv6Literal("x:1")).isFalse();
        assertThat(FailedLoginMonitor.isIpv6Literal("")).isFalse();
    }

    private void recordFailures(final String address, final int count) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(address);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        for (int failure = 0; failure < count; failure++) {
            monitor.onAuthenticationFailure(new AuthenticationFailureBadCredentialsEvent(
                    UsernamePasswordAuthenticationToken.unauthenticated("user@example.com", "wrong"),
                    new BadCredentialsException("Bad credentials")));
        }
    }
}
