package org.apolenkov.application.domain.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SessionStatsDto Core Tests")
class SessionStatsDtoTest {

    @Test
    @DisplayName("Should create valid session stats")
    void shouldCreateValidSessionStats() {
        final SessionStatsDto stats = SessionStatsDto.builder()
                .deckId(1L)
                .viewed(10)
                .correct(8)
                .hard(1)
                .sessionDurationMs(60000L)
                .totalAnswerDelayMs(15000L)
                .knownCardIdsDelta(List.of(1L, 2L))
                .build();

        assertThat(stats.deckId()).isEqualTo(1L);
        assertThat(stats.viewed()).isEqualTo(10);
        assertThat(stats.correct()).isEqualTo(8);
        assertThat(stats.knownCardIdsDelta()).hasSize(2).contains(1L, 2L);
    }

    @Test
    @DisplayName("Should handle zero values")
    void shouldHandleZeroValues() {
        assertThatThrownBy(this::createInvalidSessionStatsWithZeroValues)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Viewed count must be positive");
    }

    private void createInvalidSessionStatsWithZeroValues() {
        SessionStatsDto.builder()
                .deckId(1L)
                .viewed(0)
                .correct(0)
                .hard(0)
                .sessionDurationMs(0L)
                .totalAnswerDelayMs(0L)
                .knownCardIdsDelta(Set.of())
                .build();
    }

    @Test
    @DisplayName("Should validate deck id")
    void shouldValidateDeckId() {
        assertThatThrownBy(this::createInvalidSessionStatsWithZeroDeckId).isInstanceOf(IllegalArgumentException.class);
    }

    private void createInvalidSessionStatsWithZeroDeckId() {
        SessionStatsDto.builder()
                .deckId(0L)
                .viewed(10)
                .correct(8)
                .hard(0)
                .sessionDurationMs(0L)
                .totalAnswerDelayMs(0L)
                .knownCardIdsDelta(null)
                .build();
    }

    @Test
    @DisplayName("Should handle null known card ids delta")
    void shouldHandleNullKnownCardIdsDelta() {
        final SessionStatsDto stats = SessionStatsDto.builder()
                .deckId(1L)
                .viewed(10)
                .correct(8)
                .hard(0)
                .sessionDurationMs(60000L)
                .totalAnswerDelayMs(15000L)
                .knownCardIdsDelta(null)
                .build();

        assertThat(stats.knownCardIdsDelta()).isNull();
    }

    @Test
    @DisplayName("Should carry hard card ids after the known card ids")
    void shouldCarryHardCardIds() {
        final SessionStatsDto stats = SessionStatsDto.builder()
                .deckId(1L)
                .viewed(3)
                .correct(1)
                .hard(2)
                .sessionDurationMs(60000L)
                .totalAnswerDelayMs(15000L)
                .knownCardIdsDelta(List.of(1L))
                .hardCardIds(List.of(2L, 3L))
                .build();

        assertThat(stats.knownCardIdsDelta()).containsExactly(1L);
        assertThat(stats.hardCardIds()).containsExactly(2L, 3L);
    }

    @Test
    @DisplayName("Should leave hard card ids null when the builder does not set them")
    void shouldLeaveHardCardIdsNullByDefault() {
        final SessionStatsDto stats = SessionStatsDto.builder()
                .deckId(1L)
                .viewed(1)
                .correct(1)
                .hard(0)
                .sessionDurationMs(1L)
                .totalAnswerDelayMs(1L)
                .knownCardIdsDelta(List.of(1L))
                .build();

        assertThat(stats.hardCardIds()).isNull();
    }

    @Test
    @DisplayName("Should keep hard card ids as the eighth record component")
    void shouldKeepComponentOrder() {
        final SessionStatsDto stats = new SessionStatsDto(1L, 2, 1, 1, 10L, 5L, List.of(1L), List.of(2L));

        assertThat(stats.knownCardIdsDelta()).containsExactly(1L);
        assertThat(stats.hardCardIds()).containsExactly(2L);
    }
}
