package org.apolenkov.application.views.practice.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.assertArg;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.Location;
import java.util.List;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.service.practice.PracticeSessionManager;
import org.apolenkov.application.service.practice.PracticeSessionService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.ViewTranslations;
import org.apolenkov.application.views.core.navigation.VaadinTestContext;
import org.apolenkov.application.views.practice.components.PracticeUIStateManager;
import org.apolenkov.application.views.practice.constants.PracticeConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("PracticeView session flow")
class PracticeViewTest {

    private static final long USER_ID = 7L;
    private static final long DECK_ID = 5L;
    private static final String DECK_TITLE = "Verbs";
    private static final Card FIRST_CARD = new Card(1L, DECK_ID, "Front 1", "Back 1", "Example 1");
    private static final Card SECOND_CARD = new Card(2L, DECK_ID, "Front 2", "Back 2", "Example 2");

    private VaadinTestContext vaadin;
    private PracticeSessionService sessionService;

    private ViewTranslations translations;

    @BeforeEach
    void setUp() {
        translations = new ViewTranslations();
        vaadin = new VaadinTestContext();
    }

    @AfterEach
    void tearDown() {
        translations.close();
        vaadin.close();
    }

    @Test
    @DisplayName("Shows the question and offers only the show answer action")
    void showsQuestion() {
        final PracticeView view = open(List.of(FIRST_CARD));

        assertThat(texts(view, H1.class)).containsExactly("Front 1");
        assertThat(texts(view, Span.class)).noneMatch(text -> text.contains("Back 1"));
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY)))
                .isTrue();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_KNOW_KEY)))
                .isFalse();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_HARD_KEY)))
                .isFalse();
    }

    @Test
    @DisplayName("Opening the answer shows the question, the answer and the example with the grading actions")
    void revealsAnswer() {
        final PracticeView view = open(List.of(FIRST_CARD));

        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));

        assertThat(texts(view, H2.class)).contains("Front 1");
        assertThat(texts(view, H1.class)).containsExactly("Back 1");
        assertThat(texts(view, Span.class)).contains("Example: Example 1");
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY)))
                .isFalse();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_KNOW_KEY)))
                .isTrue();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_HARD_KEY)))
                .isTrue();
    }

    @Test
    @DisplayName("Grading a card advances to the next question and updates the progress")
    void gradingAdvancesToNextCard() {
        final PracticeView view = open(List.of(FIRST_CARD, SECOND_CARD));

        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_KNOW_KEY));

        assertThat(texts(view, H1.class)).containsExactly("Front 2");
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY)))
                .isTrue();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_KNOW_KEY)))
                .isFalse();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_HARD_KEY)))
                .isFalse();
        assertThat(progressText(view)).isEqualTo("Card 2 of 2 | Viewed: 1 | Correct: 1 | Hard: 0 | Progress: 50%");
    }

    @Test
    @DisplayName("The last grading shows the summary and offers repeat hard, back to deck and back to decks")
    void gradingLastCardShowsCompletion() {
        final PracticeView view = open(List.of(FIRST_CARD, SECOND_CARD));

        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_KNOW_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_HARD_KEY));

        assertThat(texts(view, H1.class))
                .containsExactly(view.getTranslation(PracticeConstants.PRACTICE_SESSION_COMPLETE_KEY, DECK_TITLE));
        assertThat(texts(view, H3.class)).containsExactly("Correct: 1/2    Hard: 1");
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_REPEAT_HARD_KEY)))
                .isTrue();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_BACK_TO_DECK_KEY)))
                .isTrue();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_BACK_TO_DECKS_KEY)))
                .isTrue();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY)))
                .isFalse();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_KNOW_KEY)))
                .isFalse();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_HARD_KEY)))
                .isFalse();
        verify(sessionService).recordSession(assertArg(stats -> {
            assertThat(stats.viewed()).isEqualTo(2);
            assertThat(stats.correct()).isEqualTo(1);
            assertThat(stats.hard()).isEqualTo(1);
            assertThat(stats.knownCardIdsDelta()).containsExactly(FIRST_CARD.getId());
            assertThat(stats.hardCardIds()).containsExactly(SECOND_CARD.getId());
        }));
    }

    @Test
    @DisplayName("A failed write keeps the complete answers and retry writes the same snapshot")
    void retryFailedSave() {
        final PracticeView view = open(List.of(FIRST_CARD, SECOND_CARD));
        doThrow(new DataAccessResourceFailureException("synthetic write failure"))
                .doAnswer(invocation -> {
                    assertThat(button(view, "practice.retrySave").isEnabled()).isFalse();
                    return null;
                })
                .when(sessionService)
                .recordSession(any(SessionStatsDto.class));

        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_KNOW_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_HARD_KEY));

        assertThat(texts(view, Span.class)).contains(view.getTranslation("practice.saveFailed"));
        ComponentTree.click(visibleButton(view, "practice.retrySave"));

        final ArgumentCaptor<SessionStatsDto> captor = ArgumentCaptor.forClass(SessionStatsDto.class);
        verify(sessionService, times(2)).recordSession(captor.capture());
        final SessionStatsDto first = captor.getAllValues().getFirst();
        assertThat(captor.getAllValues().getLast()).isSameAs(first);
        assertThat(first.knownCardIdsDelta()).containsExactly(FIRST_CARD.getId());
        assertThat(first.hardCardIds()).containsExactly(SECOND_CARD.getId());
        assertThat(texts(view, H1.class))
                .containsExactly(view.getTranslation(PracticeConstants.PRACTICE_SESSION_COMPLETE_KEY, DECK_TITLE));
        assertThat(effectiveVisible(button(view, "practice.retrySave"))).isFalse();
        ComponentTree.click(button(view, "practice.retrySave"));
        verify(sessionService, times(2)).recordSession(any(SessionStatsDto.class));
    }

    @Test
    @DisplayName("Back is blocked during saving but allows leaving after a failed write")
    void leaveAfterFailedSave() {
        final PracticeView view = open(List.of(FIRST_CARD));
        final Button back = visibleButton(view, PracticeConstants.COMMON_BACK_KEY);
        doAnswer(invocation -> {
                    assertThat(back.isEnabled()).isFalse();
                    ComponentTree.click(back);
                    verify(UI.getCurrent(), never()).navigate("deck/" + DECK_ID);
                    throw new DataAccessResourceFailureException("synthetic write failure");
                })
                .when(sessionService)
                .recordSession(any(SessionStatsDto.class));

        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_KNOW_KEY));

        assertThat(back.isEnabled()).isTrue();
        assertThat(visibleButton(view, "practice.retrySave").isEnabled()).isTrue();
        assertThat(ComponentTree.findAll(view, Span.class).stream()
                        .filter(PracticeViewTest::effectiveVisible)
                        .map(Span::getText)
                        .toList())
                .contains("Your answers are not saved. If you leave without retrying, they will be lost.");
        ComponentTree.click(back);

        verify(UI.getCurrent()).navigate("deck/" + DECK_ID);
        ComponentTree.click(button(view, "practice.retrySave"));
        verify(sessionService).recordSession(any(SessionStatsDto.class));
    }

    @Test
    @DisplayName("Repeat opens only the hard card and requires revealing its answer again")
    void repeatHardOpensOnlyMissedCard() {
        final PracticeView view = open(List.of(FIRST_CARD, SECOND_CARD));
        PracticeSessionServiceStub.repeat(sessionService, DECK_ID, List.of(SECOND_CARD));

        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_KNOW_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_HARD_KEY));
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_REPEAT_HARD_KEY));

        assertThat(texts(view, H1.class)).containsExactly("Front 2");
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY)))
                .isTrue();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_KNOW_KEY)))
                .isFalse();
        assertThat(effectiveVisible(button(view, PracticeConstants.PRACTICE_HARD_KEY)))
                .isFalse();
        ComponentTree.click(visibleButton(view, PracticeConstants.PRACTICE_SHOW_ANSWER_KEY));
        assertThat(texts(view, H1.class)).containsExactly("Back 2");
    }

    private PracticeView open(final List<Card> cards) {
        final Deck deck = new Deck(DECK_ID, USER_ID, DECK_TITLE, null);
        sessionService = PracticeSessionServiceStub.over(deck, cards);
        final PracticeView view = new PracticeView(
                sessionService, new PracticeSessionManager(), new PracticeUIStateManager(), mock(), mock());
        ReflectionTestUtils.invokeMethod(view, "init");

        final BeforeEvent event = mock(BeforeEvent.class);
        when(event.getLocation()).thenReturn(new Location("practice"));
        view.setParameter(event, String.valueOf(DECK_ID));
        return view;
    }

    private static List<String> texts(final PracticeView view, final Class<? extends Component> type) {
        return ComponentTree.findAll(view, type).stream()
                .map(component -> component.getElement().getText())
                .toList();
    }

    private static String progressText(final PracticeView view) {
        return ComponentTree.findAll(view, Span.class).stream()
                .filter(span -> span.hasClassName(PracticeConstants.PRACTICE_PROGRESS_TEXT_CLASS))
                .map(Span::getText)
                .findFirst()
                .orElseThrow();
    }

    private static Button button(final PracticeView view, final String key) {
        final String text = view.getTranslation(key);
        return ComponentTree.findAll(view, Button.class).stream()
                .filter(candidate -> text.equals(candidate.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No button with text " + text));
    }

    private static Button visibleButton(final PracticeView view, final String key) {
        final String text = view.getTranslation(key);
        return ComponentTree.findAll(view, Button.class).stream()
                .filter(candidate -> text.equals(candidate.getText()))
                .filter(PracticeViewTest::effectiveVisible)
                .findFirst()
                .orElseThrow(() -> new AssertionError("No visible button with text " + text));
    }

    private static boolean effectiveVisible(final Component component) {
        return component.isVisible()
                && component.getParent().map(PracticeViewTest::effectiveVisible).orElse(true);
    }
}
