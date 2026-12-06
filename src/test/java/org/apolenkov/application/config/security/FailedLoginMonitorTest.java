package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Checks that failed sign-ins recorded from many threads for one address are counted exactly.
 */
@DisplayName("FailedLoginMonitor concurrency")
class FailedLoginMonitorTest {

    private static final int THREADS = 8;
    private static final int FAILURES_PER_THREAD = 25;
    private static final int MAX_FAILED_ATTEMPTS = 5;

    // Documentation address (RFC 5737)
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String CLIENT = "192.0.2.10";

    private FailedLoginMonitor monitor;
    private Logger securityLogger;
    private ListAppender<ILoggingEvent> alerts;

    @BeforeEach
    void setUp() {
        monitor = new FailedLoginMonitor();
        ReflectionTestUtils.setField(monitor, "maxFailedAttempts", MAX_FAILED_ATTEMPTS);
        ReflectionTestUtils.setField(monitor, "failedAttemptsWindowMinutes", 15);

        securityLogger = (Logger) LoggerFactory.getLogger("org.apolenkov.application.security");
        alerts = new ListAppender<>();
        alerts.start();
        securityLogger.addAppender(alerts);
    }

    @AfterEach
    void tearDown() {
        securityLogger.detachAppender(alerts);
        alerts.stop();
    }

    @Test
    @DisplayName("Concurrent failures from one address give an exact count and one alert")
    void concurrentFailuresAreCountedExactly() throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            final List<Future<Void>> results = new ArrayList<>();
            for (int thread = 0; thread < THREADS; thread++) {
                results.add(pool.submit(recordFailures(start)));
            }
            start.countDown();
            for (final Future<Void> result : results) {
                result.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(monitor.failedAttemptsFrom(CLIENT)).isEqualTo(THREADS * FAILURES_PER_THREAD);
        assertThat(alerts.list).hasSize(1);
    }

    private Callable<Void> recordFailures(final CountDownLatch start) {
        return () -> {
            final MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRemoteAddr(CLIENT);
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            try {
                start.await();
                for (int attempt = 0; attempt < FAILURES_PER_THREAD; attempt++) {
                    monitor.onAuthenticationFailure(new AuthenticationFailureBadCredentialsEvent(
                            UsernamePasswordAuthenticationToken.unauthenticated("user@example.com", "wrong"),
                            new BadCredentialsException("Bad credentials")));
                }
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
            return null;
        };
    }
}
