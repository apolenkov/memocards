package org.apolenkov.application.domain.port;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apolenkov.application.domain.schedule.CardSchedule;

/**
 * Domain port for the spaced repetition schedule of cards.
 *
 * <p>The deck of a card is never stored here: every deck query reads it from {@code cards}.</p>
 */
public interface CardScheduleRepository {

    /**
     * Inserts a placeholder row (box 0, due today, no lapses or reviews, both dates empty) for each card
     * that has no row, in the order of the given ids. A card that has a row, or whose row another
     * transaction inserted first, is skipped; in the second case the call waits until that transaction ends.
     *
     * @param cardIdsAscending card ids in ascending order (the fixed order avoids deadlocks)
     * @param today day of the due date of the placeholders
     * @return ids of the cards for which this call inserted a row
     */
    Set<Long> insertPlaceholders(Collection<Long> cardIdsAscending, LocalDate today);

    /**
     * Reads the rows of the given cards and locks them until the end of the transaction
     * ({@code SELECT ... FOR UPDATE ORDER BY card_id}).
     *
     * @param cardIdsAscending card ids in ascending order
     * @return rows by card id in ascending card id order; cards without a row are absent
     */
    Map<Long, CardSchedule> findForUpdate(Collection<Long> cardIdsAscending);

    /**
     * Writes the state of a card.
     *
     * @param cardId card identifier
     * @param schedule new state
     */
    void update(long cardId, CardSchedule schedule);

    /**
     * Finds the cards of a deck that are due: they have a row with a due date up to the given day.
     * Order: due date, box (lower first), card id.
     *
     * @param deckId deck identifier, read from the cards
     * @param today last day included
     * @param limit maximum number of ids
     * @return card ids in the order above
     */
    List<Long> findDueCardIds(long deckId, LocalDate today, int limit);

    /**
     * Finds the new cards of a deck: cards without a row, in card id order.
     *
     * @param deckId deck identifier
     * @param limit maximum number of ids
     * @return card ids in ascending order
     */
    List<Long> findNewCardIds(long deckId, int limit);

    /**
     * Counts the cards of a deck that got their first answer on a day.
     *
     * @param deckId deck identifier, read from the cards
     * @param date the day
     * @return number of cards with this introduction day
     */
    int countIntroducedOn(long deckId, LocalDate date);

    /**
     * Deletes the rows of all cards of a deck.
     *
     * @param deckId deck identifier
     */
    void deleteByDeck(long deckId);
}
