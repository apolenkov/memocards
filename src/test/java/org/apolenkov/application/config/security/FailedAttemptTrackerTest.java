package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.apolenkov.application.config.security.SecurityAuditAspect.FailedAttemptTracker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Failed sign-in counter")
class FailedAttemptTrackerTest {

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Instant START = Instant.parse("2026-01-01T10:00:00Z");

    @Test
    @DisplayName("Counts failures inside the window")
    void shouldCountFailuresInsideWindow() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);

        int count = 0;
        for (int i = 0; i < 5; i++) {
            count = tracker.recordFailure(START.plus(Duration.ofMinutes(i * 3L)));
        }

        assertThat(count).isEqualTo(5);
    }

    @Test
    @DisplayName("Starts a new window when the old one has passed")
    void shouldStartNewWindowAfterItPassed() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);
        for (int i = 0; i < 4; i++) {
            tracker.recordFailure(START.plusSeconds(i));
        }

        final int count = tracker.recordFailure(START.plus(Duration.ofMinutes(44)));

        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("Reports idle trackers as older than the cutoff")
    void shouldReportIdleTrackerAsOld() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);
        tracker.recordFailure(START);

        assertThat(tracker.isOlderThan(START.plus(WINDOW))).isTrue();
        assertThat(tracker.isOlderThan(START.minusSeconds(1))).isFalse();
    }
}
