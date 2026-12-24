package org.apolenkov.application.config.security;

import static org.apolenkov.application.testsupport.DocumentationAddresses.IPV4_LITERAL;
import static org.apolenkov.application.testsupport.DocumentationAddresses.IPV6_LITERAL;
import static org.apolenkov.application.testsupport.DocumentationAddresses.IPV6_LOOPBACK;
import static org.apolenkov.application.testsupport.DocumentationAddresses.MAPPED_IPV4_LITERAL;
import static org.apolenkov.application.testsupport.DocumentationAddresses.RESERVATION_CLIENT;
import static org.apolenkov.application.testsupport.DocumentationAddresses.RESERVATION_IPV6_NETWORK;
import static org.apolenkov.application.testsupport.DocumentationAddresses.RESERVATION_IPV6_OTHER_NETWORK;
import static org.apolenkov.application.testsupport.DocumentationAddresses.RESERVATION_IPV6_SAME_NETWORK;
import static org.apolenkov.application.testsupport.DocumentationAddresses.RESERVATION_LINK_LOCAL;
import static org.apolenkov.application.testsupport.DocumentationAddresses.RESERVATION_MAPPED_CLIENT;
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
            assertThat(monitor.tryStartAttempt(RESERVATION_CLIENT)).isTrue();
        }

        assertThat(monitor.tryStartAttempt(RESERVATION_CLIENT)).isFalse();
    }

    @Test
    @DisplayName("A released reservation lets another sign-in start")
    void releasedReservationAllowsAnotherAttempt() {
        for (int attempt = 0; attempt < LIMIT; attempt++) {
            monitor.tryStartAttempt(RESERVATION_CLIENT);
        }

        monitor.finishAttempt(RESERVATION_CLIENT);

        assertThat(monitor.tryStartAttempt(RESERVATION_CLIENT)).isTrue();
    }

    @Test
    @DisplayName("Failures and sign-ins in progress share one limit")
    void failuresAndAttemptsInProgressShareTheLimit() {
        recordFailures(RESERVATION_CLIENT, 3);

        assertThat(monitor.tryStartAttempt(RESERVATION_CLIENT)).isTrue();
        assertThat(monitor.tryStartAttempt(RESERVATION_CLIENT)).isTrue();
        assertThat(monitor.tryStartAttempt(RESERVATION_CLIENT)).isFalse();
    }

    @Test
    @DisplayName("A client with no failures and nothing in progress is forgotten")
    void clientWithNothingLeftIsForgotten() {
        monitor.tryStartAttempt(RESERVATION_CLIENT);
        monitor.finishAttempt(RESERVATION_CLIENT);

        final Map<?, ?> trackers = (Map<?, ?>) ReflectionTestUtils.getField(monitor, "failedLoginAttempts");
        assertThat(trackers).isEmpty();
    }

    @Test
    @DisplayName("A client with failures is kept after its sign-in ends")
    void clientWithFailuresIsKept() {
        recordFailures(RESERVATION_CLIENT, 2);
        monitor.tryStartAttempt(RESERVATION_CLIENT);
        monitor.finishAttempt(RESERVATION_CLIENT);

        assertThat(monitor.failedAttemptsFrom(RESERVATION_CLIENT)).isEqualTo(2);
    }

    @Test
    @DisplayName("IPv6 addresses of one /64 network share the count, another network does not")
    void ipv6AddressesOfOneNetworkShareTheCount() {
        for (int attempt = 0; attempt < LIMIT; attempt++) {
            final String address = attempt % 2 == 0 ? RESERVATION_IPV6_NETWORK : RESERVATION_IPV6_SAME_NETWORK;
            assertThat(monitor.tryStartAttempt(address)).isTrue();
        }

        assertThat(monitor.tryStartAttempt(RESERVATION_IPV6_NETWORK)).isFalse();
        assertThat(monitor.tryStartAttempt(RESERVATION_IPV6_SAME_NETWORK)).isFalse();
        assertThat(monitor.tryStartAttempt(RESERVATION_IPV6_OTHER_NETWORK)).isTrue();
    }

    @Test
    @DisplayName("Failures from IPv6 addresses of one network are added up")
    void failuresFromOneIpv6NetworkAreAddedUp() {
        recordFailures(RESERVATION_IPV6_NETWORK, 2);
        recordFailures(RESERVATION_IPV6_SAME_NETWORK, 3);

        assertThat(monitor.isBlocked(RESERVATION_IPV6_NETWORK)).isTrue();
        assertThat(monitor.isBlocked(RESERVATION_IPV6_OTHER_NETWORK)).isFalse();
    }

    @Test
    @DisplayName("Client keys: IPv4 as it is, IPv6 as its /64 network, mapped IPv4 as IPv4")
    void clientKeys() {
        assertThat(FailedLoginMonitor.clientKey(RESERVATION_CLIENT)).isEqualTo(RESERVATION_CLIENT);
        assertThat(FailedLoginMonitor.clientKey("unknown")).isEqualTo("unknown");
        assertThat(FailedLoginMonitor.clientKey(RESERVATION_MAPPED_CLIENT)).isEqualTo(RESERVATION_CLIENT);
        assertThat(FailedLoginMonitor.clientKey(RESERVATION_IPV6_NETWORK)).isEqualTo("20010db800010002/64");
        assertThat(FailedLoginMonitor.clientKey(RESERVATION_IPV6_SAME_NETWORK)).isEqualTo("20010db800010002/64");
        assertThat(FailedLoginMonitor.clientKey(RESERVATION_IPV6_OTHER_NETWORK)).isEqualTo("20010db800010003/64");
        assertThat(FailedLoginMonitor.clientKey(RESERVATION_LINK_LOCAL + "%eth0"))
                .isEqualTo(FailedLoginMonitor.clientKey(RESERVATION_LINK_LOCAL));
        assertThat(FailedLoginMonitor.clientKey("not:an:address")).isEqualTo("not:an:address");
        // Text that is not an address is kept as it is
        assertThat(FailedLoginMonitor.clientKey("cafe:babe:host.example")).isEqualTo("cafe:babe:host.example");
        assertThat(FailedLoginMonitor.clientKey("cafe.babe%eth:0")).isEqualTo("cafe.babe%eth:0");
        assertThat(FailedLoginMonitor.clientKey(".:1")).isEqualTo(".:1");
        assertThat(FailedLoginMonitor.clientKey("%eth0:1")).isEqualTo("%eth0:1");
    }

    @Test
    @DisplayName("Only text written as an IPv6 address is parsed, so a client address never reaches DNS")
    void onlyIpv6LiteralsAreParsed() {
        assertThat(FailedLoginMonitor.isIpv6Literal(IPV6_LITERAL)).isTrue();
        assertThat(FailedLoginMonitor.isIpv6Literal(IPV6_LOOPBACK)).isTrue();
        assertThat(FailedLoginMonitor.isIpv6Literal(MAPPED_IPV4_LITERAL)).isTrue();
        assertThat(FailedLoginMonitor.isIpv6Literal(IPV4_LITERAL)).isFalse();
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
