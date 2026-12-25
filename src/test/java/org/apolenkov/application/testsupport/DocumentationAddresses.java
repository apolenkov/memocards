package org.apolenkov.application.testsupport;

/**
 * Client addresses for tests, taken from the documentation ranges of RFC 5737 (IPv4) and RFC 3849 (IPv6),
 * so a test never reaches a real host. The loopback and link-local addresses stay inside the machine.
 */
@SuppressWarnings("PMD.AvoidUsingHardCodedIP") // The constants are the documentation addresses themselves
public final class DocumentationAddresses {

    /** Client of a failed sign-in through the login form. */
    public static final String FAILED_LOGIN_FORM_CLIENT = "198.51.100.7";

    /** Client of a failed sign-in through the login page. */
    public static final String FAILED_LOGIN_PAGE_CLIENT = "198.51.100.8";

    /** Client whose failures are recorded from several threads at once. */
    public static final String CONCURRENT_FAILURE_CLIENT = "192.0.2.10";

    /** Client of a failed sign-in through the login form in the rate limit test. */
    public static final String RATE_LIMIT_FORM_CLIENT = "198.51.100.31";

    /** Client of the login page in the rate limit test. */
    public static final String RATE_LIMIT_PAGE_CLIENT = "198.51.100.32";

    /** Client of the log sanitization test. */
    public static final String SANITIZATION_CLIENT = "198.51.100.9";

    /** Client below the limit in the rate limit test. */
    public static final String RATE_LIMIT_COUNT_CLIENT = "198.51.100.33";

    /** Another client in the rate limit test, from the third documentation range. */
    public static final String RATE_LIMIT_OTHER_CLIENT = "203.0.113.31";

    /** Client of a parallel burst of sign-ins. */
    public static final String RATE_LIMIT_BURST_CLIENT = "198.51.100.34";

    /** Client of the reservation tests. */
    public static final String RESERVATION_CLIENT = "192.0.2.20";

    /** IPv4-mapped form of {@link #RESERVATION_CLIENT}. */
    public static final String RESERVATION_MAPPED_CLIENT = "::ffff:192.0.2.20";

    /** IPv6 address of one /64 network. */
    public static final String RESERVATION_IPV6_NETWORK = "2001:db8:1:2:aaaa:bbbb:cccc:dddd";

    /** Another address of the same /64 network. */
    public static final String RESERVATION_IPV6_SAME_NETWORK = "2001:db8:1:2:1111:2222:3333:4444";

    /** Address of another /64 network. */
    public static final String RESERVATION_IPV6_OTHER_NETWORK = "2001:db8:1:3::1";

    /** Link-local IPv6 address with a zone suffix added by the test. */
    public static final String RESERVATION_LINK_LOCAL = "fe80::1";

    /** IPv6 documentation address tested as an IPv6 literal. */
    public static final String IPV6_LITERAL = "2001:db8::1";

    /** IPv6 loopback address. */
    public static final String IPV6_LOOPBACK = "::1";

    /** IPv4-mapped documentation address tested as an IPv6 literal. */
    public static final String MAPPED_IPV4_LITERAL = "::ffff:192.0.2.1";

    /** IPv4 documentation address tested as not an IPv6 literal. */
    public static final String IPV4_LITERAL = "192.0.2.1";

    private DocumentationAddresses() {
        throw new UnsupportedOperationException("Utility class");
    }
}
