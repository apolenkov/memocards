package org.apolenkov.application.domain.schedule;

import java.time.LocalDate;

/**
 * Schedule state of one card: where it stands on the ladder of boxes and when it is due.
 * Immutable value with validation in the compact constructor.
 *
 * @param box box of the ladder, from {@value #MIN_BOX} (learning) to {@value #MAX_BOX}
 * @param dueDate day the card is due (never null)
 * @param lapses number of hard answers given in box 1 or higher (must be non-negative)
 * @param reviews number of applied answers (must be non-negative)
 * @param introducedOn day a new card got its first answer; null for cards taken over from the known list
 * @param lastReviewedOn day of the last applied answer; null until the first answer
 */
public record CardSchedule(
        int box, LocalDate dueDate, int lapses, int reviews, LocalDate introducedOn, LocalDate lastReviewedOn) {

    /**
     * Lowest box: the card is being learned and is due today.
     */
    public static final int MIN_BOX = 0;

    /**
     * Highest box of the ladder.
     */
    public static final int MAX_BOX = 7;

    /**
     * Compact constructor with validation.
     *
     * @throws IllegalArgumentException if any parameter violates constraints
     */
    public CardSchedule {
        if (box < MIN_BOX || box > MAX_BOX) {
            throw new IllegalArgumentException("Box must be between " + MIN_BOX + " and " + MAX_BOX + ", got: " + box);
        }
        if (dueDate == null) {
            throw new IllegalArgumentException("Due date cannot be null");
        }
        if (lapses < 0) {
            throw new IllegalArgumentException("Lapses cannot be negative, got: " + lapses);
        }
        if (reviews < 0) {
            throw new IllegalArgumentException("Reviews cannot be negative, got: " + reviews);
        }
    }
}
