package org.apolenkov.application.views.practice.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.assertArg;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.router.BeforeEvent;
import java.time.Instant;
import java.util.List;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.service.practice.PracticeSession;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.core.exception.EntityNotFoundException;
import org.apolenkov.application.views.practice.components.PracticeActions;
import org.apolenkov.application.views.practice.components.PracticeCongratulations;
import org.apolenkov.application.views.practice.constants.PracticeConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayName("Ways into and out of a practice session")
class PracticeEndingsTest {

    private static final long DECK_ID = 5L;
    private static final Deck DECK = new Deck(DECK_ID, 7L, "Verbs", null);
    private static final Card FIRST = new Card(1L, DECK_ID, "Front 1", "Back 1", null);
    private static final Card SECOND = new Card(2L, DECK_ID, "Front 2", "Back 2", null);

    private TestUi screen;
    private PracticeViewFixture practice;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        practice = new PracticeViewFixture(screen, DECK);
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("Repeating the hard cards starts a new session with them only")
    void repeatsHardCards() {
        final PracticeView view = practice.open(List.of(FIRST, SECOND), "practice/5");
        when(practice.service().startRepeatSession(DECK_ID, List.of(SECOND)))
                .thenReturn(PracticeSession.create(DECK_ID, List.of(SECOND), Instant.now()));
        answer(view, PracticeConstants.PRACTICE_KNOW_KEY);
        answer(view, PracticeConstants.PRACTICE_HARD_KEY);

        screen.click(view, PracticeConstants.PRACTICE_REPEAT_HARD_KEY);

        assertThat(question(view)).isEqualTo("Front 2");
        answer(view, PracticeConstants.PRACTICE_KNOW_KEY);
        final ArgumentCaptor<SessionStatsDto> recorded = ArgumentCaptor.forClass(SessionStatsDto.class);
        verify(practice.service(), times(2)).recordSession(recorded.capture());
        assertThat(recorded.getValue().viewed()).isEqualTo(1);
        assertThat(recorded.getValue().knownCardIdsDelta()).containsExactly(SECOND.getId());
    }

    @Test
    @DisplayName("The summary leads back to the decks")
    void summaryLeadsBack() {
        final PracticeView view = practice.open(List.of(FIRST), "practice/5");
        answer(view, PracticeConstants.PRACTICE_KNOW_KEY);

        final PracticeActions actions =
                ComponentTree.findAll(view, PracticeActions.class).getFirst();
        assertThat(actions.isVisible()).isTrue();
        screen.click(actions, PracticeConstants.PRACTICE_BACK_TO_DECKS_KEY);

        assertThat(screen.routes()).containsExactly("decks");
    }

    @Test
    @DisplayName("The summary opens the practised deck")
    void summaryOpensDeck() {
        final PracticeView view = practice.open(List.of(FIRST), "practice/5");
        answer(view, PracticeConstants.PRACTICE_KNOW_KEY);

        final PracticeActions actions =
                ComponentTree.findAll(view, PracticeActions.class).getFirst();
        assertThat(actions.isVisible()).isTrue();
        screen.click(actions, PracticeConstants.PRACTICE_BACK_TO_DECK_KEY);

        assertThat(screen.routes()).containsExactly("deck/5");
    }

    @Test
    @DisplayName("Leaving in the middle opens the deck and records nothing")
    void leavesInTheMiddle() {
        final PracticeView view = practice.open(List.of(FIRST), "practice/5");

        screen.click(view, PracticeConstants.COMMON_BACK_KEY);

        assertThat(screen.routes()).containsExactly("deck/5");
        verify(practice.service(), never()).recordSession(any());
    }

    @Test
    @DisplayName("A deck with no cards left to learn shows the congratulations and leads to the deck")
    void nothingLeftToLearn() {
        final PracticeView view = practice.open(List.of(), "practice/5");

        assertCongratulations(view, PracticeConstants.PRACTICE_ALL_KNOWN_TITLE_KEY);
    }

    @Test
    @DisplayName("Without due cards the schedule says so and leads to the deck")
    void nothingDue() {
        final PracticeView view = practice.open(List.of(FIRST), "practice/5?mode=due");

        assertCongratulations(view, PracticeConstants.PRACTICE_DUE_EMPTY_TITLE_KEY);
    }

    @Test
    @DisplayName("Due cards are practised in the order of the schedule")
    void practisesDueCards() {
        practice.schedule(List.of(SECOND, FIRST));

        final PracticeView view = practice.open(List.of(), "practice/5?mode=due");
        assertThat(question(view)).isEqualTo("Front 2");
        answer(view, PracticeConstants.PRACTICE_KNOW_KEY);
        assertThat(question(view)).isEqualTo("Front 1");

        practice.publishAllKnown();
        assertThat(congratulations(view).isVisible()).isFalse();
    }

    @Test
    @DisplayName("When the last cards become known elsewhere the session is recorded and ends")
    void endsWhenCardsBecomeKnownElsewhere() {
        final PracticeView view = practice.open(List.of(FIRST, SECOND), "practice/5");
        answer(view, PracticeConstants.PRACTICE_KNOW_KEY);

        practice.publishAllKnown();

        verify(practice.service())
                .recordSession(assertArg(
                        (SessionStatsDto stats) -> assertThat(stats.viewed()).isEqualTo(1)));
        assertCongratulations(view, PracticeConstants.PRACTICE_ALL_KNOWN_TITLE_KEY);
    }

    @Test
    @DisplayName("A screen that was left ignores later progress")
    void leftScreenIgnoresProgress() {
        final PracticeView view = practice.open(List.of(FIRST, SECOND), "practice/5");

        screen.hide(view);
        practice.publishAllKnown();

        verify(practice.service(), never()).recordSession(any());
        assertThat(congratulations(view).isVisible()).isFalse();
    }

    @Test
    @DisplayName("A wrong or an unknown deck number leads back to the decks")
    void refusesUnknownDeck() {
        final PracticeView view = practice.open(List.of(FIRST), "practice/5");
        final BeforeEvent event = PracticeViewFixture.enter("practice");

        assertThatThrownBy(() -> view.setParameter(event, "verbs"))
                .isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining(screen.text(PracticeConstants.PRACTICE_INVALID_ID_KEY));
        assertThatThrownBy(() -> view.setParameter(event, "6"))
                .isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining(screen.text(PracticeConstants.DECK_NOT_FOUND_KEY));
    }

    private void assertCongratulations(final PracticeView view, final String title) {
        final PracticeCongratulations congratulations = congratulations(view);
        assertThat(congratulations.isVisible()).isTrue();
        assertThat(ComponentTree.findAll(congratulations, H2.class).getFirst().getText())
                .isEqualTo(screen.text(title));

        screen.click(congratulations, PracticeConstants.PRACTICE_BACK_TO_DECK_KEY);
        assertThat(screen.routes()).containsExactly("deck/5");
    }

    private static PracticeCongratulations congratulations(final PracticeView view) {
        return ComponentTree.findAll(view, PracticeCongratulations.class).getFirst();
    }

    private void answer(final PracticeView view, final String grade) {
        screen.click(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY);
        screen.click(view, grade);
    }

    private static String question(final PracticeView view) {
        return ComponentTree.findAll(view, H1.class).getFirst().getText();
    }
}
