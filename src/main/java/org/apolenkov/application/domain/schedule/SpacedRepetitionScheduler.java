package org.apolenkov.application.domain.schedule;

import java.time.LocalDate;

/**
 * Pure scheduler of a ladder of boxes (Leitner boxes) with fixed intervals.
 *
 * <p>Box 0 means learning: due the same day. Boxes 1 to 7 wait 1, 3, 7, 14, 30, 60 and 120 days.
 * Know moves a card one box up (a card without a state goes to box 1, box 7 stays); hard moves it to
 * box 0. A know answer in box 1 or higher on the day the card was already reviewed changes nothing.
 * The scheduler has no state and no clock: the caller passes the date.</p>
 */
public final class SpacedRepetitionScheduler {

    /**
     * Days to wait in each box, indexed by box. These constants are the only place of the interval table.
     */
    private static final int[] INTERVAL_DAYS = {0, 1, 3, 7, 14, 30, 60, 120};

    private static final int FIRST_REVIEWED_BOX = 1;

    private SpacedRepetitionScheduler() {
        // Utility class
    }

    /**
     * Computes the state of a card after an answer.
     *
     * @param stateOrNull current state of the card, or null for a card that has no schedule yet
     * @param grade the answer
     * @param today the review date
     * @return the next state; the same instance as {@code stateOrNull} when the answer changes nothing
     * @throws IllegalArgumentException if grade or today is null
     */
    public static CardSchedule next(final CardSchedule stateOrNull, final Grade grade, final LocalDate today) {
        if (grade == null) {
            throw new IllegalArgumentException("Grade cannot be null");
        }
        if (today == null) {
            throw new IllegalArgumentException("Date cannot be null");
        }
        if (stateOrNull == null) {
            return firstAnswer(grade, today);
        }
        return grade == Grade.KNOW ? know(stateOrNull, today) : hard(stateOrNull, today);
    }

    /**
     * Returns the number of days a card waits in a box.
     *
     * @param box box from 0 to 7
     * @return interval in days
     * @throws IllegalArgumentException if the box is outside 0..7
     */
    public static int intervalDays(final int box) {
        if (box < CardSchedule.MIN_BOX || box > CardSchedule.MAX_BOX) {
            throw new IllegalArgumentException(
                    "Box must be between " + CardSchedule.MIN_BOX + " and " + CardSchedule.MAX_BOX + ", got: " + box);
        }
        return INTERVAL_DAYS[box];
    }

    private static CardSchedule firstAnswer(final Grade grade, final LocalDate today) {
        if (grade == Grade.KNOW) {
            return new CardSchedule(
                    FIRST_REVIEWED_BOX, today.plusDays(intervalDays(FIRST_REVIEWED_BOX)), 0, 1, today, today);
        }
        return new CardSchedule(CardSchedule.MIN_BOX, today, 0, 1, today, today);
    }

    private static CardSchedule know(final CardSchedule state, final LocalDate today) {
        if (state.box() >= FIRST_REVIEWED_BOX && today.equals(state.lastReviewedOn())) {
            return state;
        }
        final int box = Math.min(state.box() + 1, CardSchedule.MAX_BOX);
        return new CardSchedule(
                box,
                today.plusDays(intervalDays(box)),
                state.lapses(),
                state.reviews() + 1,
                state.introducedOn(),
                today);
    }

    private static CardSchedule hard(final CardSchedule state, final LocalDate today) {
        final int lapse = state.box() >= FIRST_REVIEWED_BOX ? 1 : 0;
        return new CardSchedule(
                CardSchedule.MIN_BOX, today, state.lapses() + lapse, state.reviews() + 1, state.introducedOn(), today);
    }
}
