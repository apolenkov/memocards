package org.apolenkov.application.domain.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("SpacedRepetitionScheduler tests")
class SpacedRepetitionSchedulerTest {

    private static final LocalDate TODAY = LocalDate.of(2030, 3, 10);
    private static final int[] INTERVALS = {0, 1, 3, 7, 14, 30, 60, 120};
    private static final int TOP_BOX = 7;
    private static final int RANDOM_WALK_STEPS = 10_000;
    private static final long RANDOM_WALK_SEED = 20_260_612L;

    private static CardSchedule state(final int box, final LocalDate lastReviewedOn) {
        return new CardSchedule(box, TODAY.minusDays(1), 4, 9, TODAY.minusDays(30), lastReviewedOn);
    }

    @ParameterizedTest(name = "box {0} waits {1} days")
    @CsvSource({"0,0", "1,1", "2,3", "3,7", "4,14", "5,30", "6,60", "7,120"})
    @DisplayName("Interval table has the eight boxes of the ladder")
    void intervalTable(final int box, final int days) {
        assertThat(SpacedRepetitionScheduler.intervalDays(box)).isEqualTo(days);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 8, 100})
    @DisplayName("Interval of a box outside 0..7 is refused")
    void intervalOutsideRange(final int box) {
        assertThatThrownBy(() -> SpacedRepetitionScheduler.intervalDays(box))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Know on a card without a schedule goes to box 1, due tomorrow, introduced today")
    void knowOnNewCard() {
        final CardSchedule next = SpacedRepetitionScheduler.next(null, Grade.KNOW, TODAY);

        assertThat(next).isEqualTo(new CardSchedule(1, TODAY.plusDays(1), 0, 1, TODAY, TODAY));
    }

    @Test
    @DisplayName("Hard on a card without a schedule goes to box 0, due today, no lapse, introduced today")
    void hardOnNewCard() {
        final CardSchedule next = SpacedRepetitionScheduler.next(null, Grade.HARD, TODAY);

        assertThat(next).isEqualTo(new CardSchedule(0, TODAY, 0, 1, TODAY, TODAY));
    }

    @ParameterizedTest(name = "know in box {0} goes to box {0}+1")
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6})
    @DisplayName("Know below the top box moves one box up and waits the interval of the new box")
    void knowMovesUp(final int box) {
        final CardSchedule before = state(box, TODAY.minusDays(1));

        final CardSchedule next = SpacedRepetitionScheduler.next(before, Grade.KNOW, TODAY);

        assertThat(next.box()).isEqualTo(box + 1);
        assertThat(next.dueDate()).isEqualTo(TODAY.plusDays(INTERVALS[box + 1]));
        assertThat(next.lapses()).isEqualTo(before.lapses());
        assertThat(next.reviews()).isEqualTo(before.reviews() + 1);
        assertThat(next.introducedOn()).isEqualTo(before.introducedOn());
        assertThat(next.lastReviewedOn()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("Know in the top box stays there and waits 120 days")
    void knowInTopBox() {
        final CardSchedule next =
                SpacedRepetitionScheduler.next(state(TOP_BOX, TODAY.minusDays(120)), Grade.KNOW, TODAY);

        assertThat(next.box()).isEqualTo(TOP_BOX);
        assertThat(next.dueDate()).isEqualTo(TODAY.plusDays(120));
        assertThat(next.reviews()).isEqualTo(10);
        assertThat(next.lastReviewedOn()).isEqualTo(TODAY);
    }

    @ParameterizedTest(name = "hard in box {0} goes to box 0")
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 7})
    @DisplayName("Hard from every box goes to box 0, due today; a lapse is counted from box 1 up")
    void hardFromEveryBox(final int box) {
        final CardSchedule before = state(box, TODAY.minusDays(1));

        final CardSchedule next = SpacedRepetitionScheduler.next(before, Grade.HARD, TODAY);

        assertThat(next.box()).isZero();
        assertThat(next.dueDate()).isEqualTo(TODAY);
        assertThat(next.lapses()).isEqualTo(before.lapses() + (box >= 1 ? 1 : 0));
        assertThat(next.reviews()).isEqualTo(before.reviews() + 1);
        assertThat(next.introducedOn()).isEqualTo(before.introducedOn());
        assertThat(next.lastReviewedOn()).isEqualTo(TODAY);
    }

    @ParameterizedTest(name = "second know on the same day in box {0}")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7})
    @DisplayName("A second know on the same day in box 1 or higher returns the state unchanged")
    void secondKnowSameDay(final int box) {
        final CardSchedule first = SpacedRepetitionScheduler.next(state(box - 1, null), Grade.KNOW, TODAY);
        assertThat(first.box()).isEqualTo(box);

        final CardSchedule second = SpacedRepetitionScheduler.next(first, Grade.KNOW, TODAY);

        assertThat(second).isEqualTo(first);
    }

    @Test
    @DisplayName("A second know on the same day for a new card keeps box 1")
    void secondKnowSameDayForNewCard() {
        final CardSchedule first = SpacedRepetitionScheduler.next(null, Grade.KNOW, TODAY);

        final CardSchedule second = SpacedRepetitionScheduler.next(first, Grade.KNOW, TODAY);

        assertThat(second).isEqualTo(first);
        assertThat(second.reviews()).isEqualTo(1);
    }

    @Test
    @DisplayName("Hard after know on the same day goes to box 0, due today, and counts a lapse")
    void hardAfterKnowSameDay() {
        final CardSchedule known = SpacedRepetitionScheduler.next(state(2, null), Grade.KNOW, TODAY);

        final CardSchedule hard = SpacedRepetitionScheduler.next(known, Grade.HARD, TODAY);

        assertThat(hard.box()).isZero();
        assertThat(hard.dueDate()).isEqualTo(TODAY);
        assertThat(hard.lapses()).isEqualTo(known.lapses() + 1);
        assertThat(hard.lastReviewedOn()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("Know after hard on the same day applies: box 1, due tomorrow")
    void knowAfterHardSameDay() {
        final CardSchedule hard = SpacedRepetitionScheduler.next(state(3, null), Grade.HARD, TODAY);
        assertThat(hard.box()).isZero();

        final CardSchedule know = SpacedRepetitionScheduler.next(hard, Grade.KNOW, TODAY);

        assertThat(know.box()).isEqualTo(1);
        assertThat(know.dueDate()).isEqualTo(TODAY.plusDays(1));
        assertThat(know.lapses()).isEqualTo(hard.lapses());
    }

    @Test
    @DisplayName("Know after a know on an earlier day applies")
    void knowOnNextDay() {
        final CardSchedule yesterday = SpacedRepetitionScheduler.next(null, Grade.KNOW, TODAY.minusDays(1));

        final CardSchedule today = SpacedRepetitionScheduler.next(yesterday, Grade.KNOW, TODAY);

        assertThat(today.box()).isEqualTo(2);
        assertThat(today.dueDate()).isEqualTo(TODAY.plusDays(3));
        assertThat(today.introducedOn()).isEqualTo(TODAY.minusDays(1));
    }

    @Test
    @DisplayName("A card taken over from known_cards (box 2, no review) goes to box 3 on know and stays not introduced")
    void takenOverCardKnow() {
        final CardSchedule takenOver = new CardSchedule(2, TODAY.minusDays(2), 0, 0, null, null);

        final CardSchedule next = SpacedRepetitionScheduler.next(takenOver, Grade.KNOW, TODAY);

        assertThat(next).isEqualTo(new CardSchedule(3, TODAY.plusDays(7), 0, 1, null, TODAY));
    }

    @Test
    @DisplayName("A card taken over from known_cards goes to box 0 on hard, counts a lapse, stays not introduced")
    void takenOverCardHard() {
        final CardSchedule takenOver = new CardSchedule(2, TODAY.minusDays(2), 0, 0, null, null);

        final CardSchedule next = SpacedRepetitionScheduler.next(takenOver, Grade.HARD, TODAY);

        assertThat(next).isEqualTo(new CardSchedule(0, TODAY, 1, 1, null, TODAY));
    }

    @Test
    @DisplayName("The introduction day of an existing state never changes")
    void introducedOnIsKept() {
        final LocalDate introduced = TODAY.minusDays(50);
        CardSchedule current = new CardSchedule(0, TODAY, 0, 1, introduced, TODAY.minusDays(1));

        current = SpacedRepetitionScheduler.next(current, Grade.KNOW, TODAY);
        current = SpacedRepetitionScheduler.next(current, Grade.HARD, TODAY.plusDays(3));
        current = SpacedRepetitionScheduler.next(current, Grade.KNOW, TODAY.plusDays(3));

        assertThat(current.introducedOn()).isEqualTo(introduced);
    }

    @Test
    @DisplayName("Seeded random walk of 10000 answers stays in boxes 0..7 and never schedules before the review date")
    void randomWalk() {
        final Random random = new Random(RANDOM_WALK_SEED);
        LocalDate day = TODAY;
        CardSchedule current = null;

        for (int step = 0; step < RANDOM_WALK_STEPS; step++) {
            if (random.nextInt(4) == 0) {
                day = day.plusDays(random.nextInt(40));
            }
            final Grade grade = random.nextInt(3) == 0 ? Grade.HARD : Grade.KNOW;

            final CardSchedule previous = current;
            current = SpacedRepetitionScheduler.next(previous, grade, day);

            assertThat(current.box()).isBetween(0, TOP_BOX);
            assertThat(current.dueDate()).isAfterOrEqualTo(day);
            assertThat(current.lapses()).isGreaterThanOrEqualTo(previous == null ? 0 : previous.lapses());
            assertThat(current.reviews()).isGreaterThanOrEqualTo(previous == null ? 1 : previous.reviews());
            if (previous != null) {
                assertThat(current.introducedOn()).isEqualTo(previous.introducedOn());
            }
        }
    }

    @Test
    @DisplayName("Null grade or null date is refused")
    void nullArguments() {
        assertThatThrownBy(() -> SpacedRepetitionScheduler.next(null, null, TODAY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpacedRepetitionScheduler.next(null, Grade.KNOW, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
