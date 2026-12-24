package org.apolenkov.application.views.practice.components;

import java.util.List;
import java.util.function.Consumer;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.service.practice.PracticeSession;
import org.apolenkov.application.service.practice.PracticeSessionService;
import org.apolenkov.application.views.shared.utils.NavigationHelper;

/**
 * Shows the end of a practice session: the statistics on the card panel and the completion buttons.
 */
public final class PracticeCompletion {

    private final PracticeSessionService sessionService;
    private final PracticeCard practiceCard;
    private final PracticeActions practiceActions;

    /**
     * Creates the completion screen over the panels of the practice view.
     *
     * @param sessionServiceParam service that calculates metrics and finds failed cards
     * @param practiceCardParam panel that shows the statistics
     * @param practiceActionsParam panel that shows the buttons
     */
    public PracticeCompletion(
            final PracticeSessionService sessionServiceParam,
            final PracticeCard practiceCardParam,
            final PracticeActions practiceActionsParam) {
        this.sessionService = sessionServiceParam;
        this.practiceCard = practiceCardParam;
        this.practiceActions = practiceActionsParam;
    }

    /**
     * Displays the statistics of a finished session and the buttons that lead further.
     *
     * @param deck practiced deck
     * @param session finished session
     * @param repeat starts a new session with the failed cards
     */
    public void show(final Deck deck, final PracticeSession session, final Consumer<List<Card>> repeat) {
        final PracticeSessionService.SessionCompletionMetrics metrics =
                sessionService.calculateCompletionMetrics(session);

        practiceCard.displayCompletion(
                deck.getTitle(),
                session.getCorrectCount(),
                metrics.totalCards(),
                session.getHardCount(),
                metrics.sessionMinutes(),
                metrics.avgSeconds());

        final long deckId = deck.getId();
        final List<Card> failedCards = sessionService.getFailedCards(deckId, session.getFailedCardIds());

        final Runnable repeatHandler = failedCards.isEmpty() ? null : () -> repeat.accept(failedCards);

        practiceActions.showCompletionButtons(
                repeatHandler, () -> NavigationHelper.navigateToDeck(deckId), NavigationHelper::navigateToDecks);
    }
}
