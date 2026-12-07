package org.apolenkov.application.config;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Clock of tests whose date can be set. The zone is the server zone, so that a date set with
 * {@link #setDate(LocalDate)} is the date the code under test sees.
 */
public final class MutableClock extends Clock {

    private static final int NOON = 12;

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.now());
    private final ZoneId zone;

    /**
     * Creates a clock in the server zone, set to the current instant.
     */
    public MutableClock() {
        this(ZoneId.systemDefault());
    }

    private MutableClock(final ZoneId zoneValue) {
        super();
        this.zone = zoneValue;
    }

    /**
     * Sets the clock to noon of a day in the clock's zone.
     *
     * @param date the day the clock shows
     */
    public void setDate(final LocalDate date) {
        now.set(date.atTime(NOON, 0).atZone(zone).toInstant());
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(final ZoneId zoneValue) {
        final MutableClock copy = new MutableClock(zoneValue);
        copy.now.set(now.get());
        return copy;
    }

    @Override
    public Instant instant() {
        return now.get();
    }
}
