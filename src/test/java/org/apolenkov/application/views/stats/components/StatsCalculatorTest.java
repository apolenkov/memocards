package org.apolenkov.application.views.stats.components;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.apolenkov.application.domain.port.StatsRepository.DeckAggregate;
import org.apolenkov.application.views.stats.components.StatsCalculator.StatsValues;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("StatsCalculator sums the deck aggregates")
class StatsCalculatorTest {

    private final StatsCalculator calculator = new StatsCalculator(Map.of(
            1L, new DeckAggregate(1, 2, 3, 4, 10, 20, 30, 40),
            2L, new DeckAggregate(100, 200, 300, 400, 5, 6, 7, 8)));

    @Test
    @DisplayName("All-time stats sum the all-time counters over every deck")
    void sumsAllTimeCounters() {
        assertThat(calculator.calculateStats(true)).isEqualTo(new StatsValues(101, 202, 303, 404));
    }

    @Test
    @DisplayName("Today's stats sum the today counters, not the all-time ones")
    void sumsTodayCounters() {
        assertThat(calculator.calculateStats(false)).isEqualTo(new StatsValues(15, 26, 37, 48));
    }

    @Test
    @DisplayName("Without decks every counter is zero")
    void emptyAggregatesGiveZeros() {
        assertThat(new StatsCalculator(Map.of()).calculateStats(true)).isEqualTo(new StatsValues(0, 0, 0, 0));
        assertThat(new StatsCalculator(Map.of()).calculateStats(false)).isEqualTo(new StatsValues(0, 0, 0, 0));
    }
}
