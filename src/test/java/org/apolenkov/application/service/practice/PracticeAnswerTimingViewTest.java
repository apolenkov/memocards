package org.apolenkov.application.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.views.practice.components.PracticeCard;
import org.apolenkov.application.views.practice.constants.PracticeConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class PracticeAnswerTimingViewTest {
    @Test
    @DisplayName("Should measure answer time from question display to reveal in the view")
    void shouldMeasureAnswerTimeFromQuestionDisplayToRevealInView() {
        final PracticeDueViewFixture fixture = new PracticeDueViewFixture(Instant.parse("2026-01-12T10:00:00Z"));
        fixture.openDueRoute();

        fixture.advanceSeconds(10);
        ReflectionTestUtils.invokeMethod(fixture.view(), "showAnswer");
        ReflectionTestUtils.invokeMethod(fixture.view(), "markLabeled", PracticeConstants.KNOW_LABEL);

        final ArgumentCaptor<SessionStatsDto> statsCaptor = ArgumentCaptor.forClass(SessionStatsDto.class);
        verify(fixture.statsUseCase()).recordSession(statsCaptor.capture());
        final SessionStatsDto stats = statsCaptor.getValue();
        assertThat(stats.viewed()).isEqualTo(1);
        assertThat(stats.correct()).isEqualTo(1);
        assertThat(stats.hard()).isZero();
        assertThat(stats.sessionDurationMs()).isEqualTo(10_000L);
        assertThat(stats.totalAnswerDelayMs()).isEqualTo(10_000L);

        final PracticeCard practiceCard = fixture.practiceCard();
        verify(practiceCard).displayCompletion("Deck 1", 1, 1, 0, 1L, 10L);
    }
}
