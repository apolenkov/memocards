package org.apolenkov.application.domain.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("CardSchedule tests")
class CardScheduleTest {

    private static final LocalDate DUE = LocalDate.of(2030, 3, 10);

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 7})
    @DisplayName("Boxes 0..7 are accepted")
    void validBox(final int box) {
        final CardSchedule schedule = new CardSchedule(box, DUE, 0, 0, null, null);

        assertThat(schedule.box()).isEqualTo(box);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 8})
    @DisplayName("A box outside 0..7 is refused")
    void invalidBox(final int box) {
        assertThatThrownBy(() -> new CardSchedule(box, DUE, 0, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Box");
    }

    @Test
    @DisplayName("A missing due date is refused")
    void missingDueDate() {
        assertThatThrownBy(() -> new CardSchedule(1, null, 0, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Due date");
    }

    @Test
    @DisplayName("Negative lapses or reviews are refused")
    void negativeCounters() {
        assertThatThrownBy(() -> new CardSchedule(1, DUE, -1, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Lapses");
        assertThatThrownBy(() -> new CardSchedule(1, DUE, 0, -1, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Reviews");
    }

    @Test
    @DisplayName("Both dates of history may be empty")
    void emptyHistoryDates() {
        final CardSchedule schedule = new CardSchedule(2, DUE, 0, 0, null, null);

        assertThat(schedule.introducedOn()).isNull();
        assertThat(schedule.lastReviewedOn()).isNull();
    }
}
