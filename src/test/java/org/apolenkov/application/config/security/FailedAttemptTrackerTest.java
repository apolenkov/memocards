package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.apolenkov.application.config.security.FailedLoginMonitor.FailedAttemptTracker;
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

    @Test
    @DisplayName("Reserves sign-ins in progress against the same limit as the failures")
    void shouldCountSignInsInProgressAgainstTheLimit() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);
        tracker.recordFailure(START);
        tracker.recordFailure(START.plusSeconds(1));

        assertThat(tracker.tryStart(START.plusSeconds(2), 4)).isTrue();
        assertThat(tracker.tryStart(START.plusSeconds(2), 4)).isTrue();
        assertThat(tracker.tryStart(START.plusSeconds(2), 4)).isFalse();

        tracker.finish();

        assertThat(tracker.tryStart(START.plusSeconds(3), 4)).isTrue();
    }

    @Test
    @DisplayName("Ignores the failures of a window that has ended when it reserves")
    void shouldIgnoreAnEndedWindowWhenReserving() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);
        for (int i = 0; i < 5; i++) {
            tracker.recordFailure(START.plusSeconds(i));
        }

        assertThat(tracker.tryStart(START.plus(WINDOW).plusSeconds(1), 5)).isTrue();
    }

    @Test
    @DisplayName("Keeps a failure counted while a sign-in is in progress")
    void shouldKeepTheCountWhileASignInIsInProgress() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);
        tracker.tryStart(START, 5);

        assertThat(tracker.recordFailure(START.plusSeconds(1))).isEqualTo(1);
        assertThat(tracker.isIdle()).isFalse();
        tracker.finish();
        assertThat(tracker.isIdle()).isFalse();
    }

    @Test
    @DisplayName("Is idle with no failure and no sign-in in progress, and is not old while one is in progress")
    void shouldBeIdleOnlyWhenNothingIsHeld() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);
        assertThat(tracker.isIdle()).isTrue();

        tracker.tryStart(START, 5);
        assertThat(tracker.isIdle()).isFalse();
        assertThat(tracker.isOlderThan(START.plus(WINDOW).plusSeconds(1))).isFalse();

        tracker.finish();
        assertThat(tracker.isIdle()).isTrue();
    }

    @Test
    @DisplayName("Is at the limit only when the count reached it and the window is still open")
    void shouldBeAtLimitOnlyInsideOpenWindow() {
        final FailedAttemptTracker tracker = new FailedAttemptTracker(START, WINDOW);
        tracker.recordFailure(START);
        tracker.recordFailure(START.plusSeconds(1));
        tracker.recordFailure(START.plusSeconds(2));

        assertThat(tracker.isAtLimit(START.plusSeconds(3), 3)).isTrue();
        assertThat(tracker.isAtLimit(START.plusSeconds(3), 4)).isFalse();
        assertThat(tracker.isAtLimit(START.plus(WINDOW), 3)).isTrue();
        assertThat(tracker.isAtLimit(START.plus(WINDOW).plusSeconds(1), 3)).isFalse();
    }
}
