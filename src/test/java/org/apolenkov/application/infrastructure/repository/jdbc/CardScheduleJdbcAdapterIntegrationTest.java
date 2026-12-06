package org.apolenkov.application.infrastructure.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.CardScheduleRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.schedule.CardSchedule;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checks the card schedule repository on a real PostgreSQL database.
 * Every test runs in a transaction that is rolled back.
 */
@Transactional
@DisplayName("Card schedule JDBC adapter integration tests")
class CardScheduleJdbcAdapterIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2030, 3, 10);
    private static final int NO_LIMIT = 1000;

    @Autowired
    private CardScheduleRepository scheduleRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeckRepository deckRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User user;
    private Deck deck;
    private Deck otherDeck;

    @BeforeEach
    void setUp() {
        user = new User();
        user.setEmail("schedule-" + UUID.randomUUID() + "@example.com");
        user.setName("schedule");
        user.setPasswordHash("hashedPassword");
        user.addRole("USER");
        user = userRepository.save(user);
        deck = deckRepository.save(new Deck(null, user.getId(), "Deck", ""));
        otherDeck = deckRepository.save(new Deck(null, user.getId(), "Other deck", ""));
    }

    @Test
    @DisplayName("A placeholder row has box 0, due today, no counters and no dates")
    void placeholderRow() {
        final long cardId = newCard(deck);

        final var inserted = scheduleRepository.insertPlaceholders(List.of(cardId), TODAY);

        assertThat(inserted).containsExactly(cardId);
        assertThat(scheduleRepository.findForUpdate(List.of(cardId)))
                .containsEntry(cardId, new CardSchedule(0, TODAY, 0, 0, null, null));
    }

    @Test
    @DisplayName("There is one row per card: a second insert returns nothing and keeps the row")
    void oneRowPerCard() {
        final long first = newCard(deck);
        final long second = newCard(deck);
        scheduleRepository.insertPlaceholders(List.of(first, second), TODAY);
        scheduleRepository.update(first, new CardSchedule(3, TODAY.plusDays(7), 1, 5, TODAY, TODAY));

        final var again = scheduleRepository.insertPlaceholders(List.of(first, second), TODAY.plusDays(5));

        assertThat(again).isEmpty();
        assertThat(rowCount(first, second)).isEqualTo(2);
        assertThat(scheduleRepository.findForUpdate(List.of(first)).get(first).box())
                .isEqualTo(3);
    }

    @Test
    @DisplayName("Only the cards without a row are reported as inserted")
    void onlyMissingCardsAreInserted() {
        final long withRow = newCard(deck);
        final long without = newCard(deck);
        scheduleRepository.insertPlaceholders(List.of(withRow), TODAY);

        final var inserted = scheduleRepository.insertPlaceholders(List.of(withRow, without), TODAY);

        assertThat(inserted).containsExactly(without);
    }

    @Test
    @DisplayName("An empty list of ids inserts and reads nothing")
    void emptyIds() {
        assertThat(scheduleRepository.insertPlaceholders(List.of(), TODAY)).isEmpty();
        assertThat(scheduleRepository.findForUpdate(List.of())).isEmpty();
    }

    @Test
    @DisplayName("Rows are read in card id order and cards without a row are absent")
    void findForUpdateOrder() {
        final long first = newCard(deck);
        final long second = newCard(deck);
        final long third = newCard(deck);
        scheduleRepository.insertPlaceholders(List.of(first, third), TODAY);

        final Map<Long, CardSchedule> rows = scheduleRepository.findForUpdate(List.of(first, second, third));

        assertThat(rows.keySet()).containsExactly(first, third);
    }

    @Test
    @DisplayName("Update writes every field, including empty dates")
    void updateWritesAllFields() {
        final long cardId = newCard(deck);
        scheduleRepository.insertPlaceholders(List.of(cardId), TODAY);
        final CardSchedule full = new CardSchedule(5, TODAY.plusDays(30), 2, 11, TODAY.minusDays(40), TODAY);
        final CardSchedule empty = new CardSchedule(2, TODAY.plusDays(3), 0, 0, null, null);

        scheduleRepository.update(cardId, full);
        assertThat(scheduleRepository.findForUpdate(List.of(cardId))).containsEntry(cardId, full);

        scheduleRepository.update(cardId, empty);
        assertThat(scheduleRepository.findForUpdate(List.of(cardId))).containsEntry(cardId, empty);
    }

    @Test
    @DisplayName("The due query keeps cards due up to today and orders by due date, box and id")
    void dueQueryFiltersAndOrders() {
        final long lateLowBox = newCard(deck);
        final long oldHighBox = newCard(deck);
        final long oldLowBoxHighId = newCard(deck);
        final long oldLowBoxLowId = newCard(deck);
        final long dueToday = newCard(deck);
        final long future = newCard(deck);
        final long fresh = newCard(deck);
        schedule(lateLowBox, 0, TODAY.minusDays(1));
        schedule(oldHighBox, 4, TODAY.minusDays(9));
        schedule(oldLowBoxHighId, 1, TODAY.minusDays(9));
        schedule(oldLowBoxLowId, 1, TODAY.minusDays(9));
        schedule(dueToday, 2, TODAY);
        schedule(future, 2, TODAY.plusDays(1));

        final List<Long> due = scheduleRepository.findDueCardIds(deck.getId(), TODAY, NO_LIMIT);

        assertThat(due)
                .containsExactly(oldLowBoxHighId, oldLowBoxLowId, oldHighBox, lateLowBox, dueToday)
                .doesNotContain(future, fresh);
    }

    @Test
    @DisplayName("The due query orders equal due dates and boxes by card id and honours the limit")
    void dueQueryOrderByIdAndLimit() {
        final long first = newCard(deck);
        final long second = newCard(deck);
        final long third = newCard(deck);
        schedule(third, 1, TODAY);
        schedule(first, 1, TODAY);
        schedule(second, 1, TODAY);

        assertThat(scheduleRepository.findDueCardIds(deck.getId(), TODAY, NO_LIMIT))
                .containsExactly(first, second, third);
        assertThat(scheduleRepository.findDueCardIds(deck.getId(), TODAY, 2)).containsExactly(first, second);
    }

    @Test
    @DisplayName("The rows of a foreign deck are never returned")
    void foreignDeckIsNeverReturned() {
        final long own = newCard(deck);
        final long foreign = newCard(otherDeck);
        final long foreignNew = newCard(otherDeck);
        schedule(own, 1, TODAY);
        schedule(foreign, 1, TODAY);

        assertThat(scheduleRepository.findDueCardIds(deck.getId(), TODAY, NO_LIMIT))
                .containsExactly(own);
        assertThat(scheduleRepository.findDueCardIds(otherDeck.getId(), TODAY, NO_LIMIT))
                .containsExactly(foreign);
        assertThat(scheduleRepository.findNewCardIds(deck.getId(), NO_LIMIT)).doesNotContain(foreign, foreignNew);
        assertThat(scheduleRepository.findNewCardIds(otherDeck.getId(), NO_LIMIT))
                .containsExactly(foreignNew);
    }

    @Test
    @DisplayName("A card moved to another deck is due in the new deck only")
    void movedCardIsDueInNewDeckOnly() {
        final long moved = newCard(deck);
        schedule(moved, 1, TODAY);

        jdbcTemplate.update("UPDATE cards SET deck_id = ? WHERE id = ?", otherDeck.getId(), moved);

        assertThat(scheduleRepository.findDueCardIds(deck.getId(), TODAY, NO_LIMIT))
                .isEmpty();
        assertThat(scheduleRepository.findDueCardIds(otherDeck.getId(), TODAY, NO_LIMIT))
                .containsExactly(moved);
    }

    @Test
    @DisplayName("New cards are the cards of the deck without a row, in id order, within the limit")
    void newCards() {
        final long first = newCard(deck);
        final long scheduled = newCard(deck);
        final long second = newCard(deck);
        final long third = newCard(deck);
        newCard(otherDeck);
        schedule(scheduled, 1, TODAY);

        assertThat(scheduleRepository.findNewCardIds(deck.getId(), NO_LIMIT)).containsExactly(first, second, third);
        assertThat(scheduleRepository.findNewCardIds(deck.getId(), 2)).containsExactly(first, second);
    }

    @Test
    @DisplayName("Introduced cards are counted per deck and day; taken-over cards are not counted")
    void countIntroduced() {
        final long todayOne = newCard(deck);
        final long todayTwo = newCard(deck);
        final long yesterday = newCard(deck);
        final long takenOver = newCard(deck);
        final long otherDeckToday = newCard(otherDeck);
        scheduleIntroduced(todayOne, TODAY);
        scheduleIntroduced(todayTwo, TODAY);
        scheduleIntroduced(yesterday, TODAY.minusDays(1));
        scheduleIntroduced(takenOver, null);
        scheduleIntroduced(otherDeckToday, TODAY);

        assertThat(scheduleRepository.countIntroducedOn(deck.getId(), TODAY)).isEqualTo(2);
        assertThat(scheduleRepository.countIntroducedOn(deck.getId(), TODAY.minusDays(1)))
                .isEqualTo(1);
        assertThat(scheduleRepository.countIntroducedOn(otherDeck.getId(), TODAY))
                .isEqualTo(1);
        assertThat(scheduleRepository.countIntroducedOn(deck.getId(), TODAY.plusDays(1)))
                .isZero();
    }

    @Test
    @DisplayName("Deleting a deck's schedule leaves the rows of other decks")
    void deleteByDeck() {
        final long own = newCard(deck);
        final long foreign = newCard(otherDeck);
        schedule(own, 1, TODAY);
        schedule(foreign, 1, TODAY);

        scheduleRepository.deleteByDeck(deck.getId());

        assertThat(rowCount(own)).isZero();
        assertThat(rowCount(foreign)).isEqualTo(1);
        assertThat(scheduleRepository.findNewCardIds(deck.getId(), NO_LIMIT)).containsExactly(own);
    }

    @Test
    @DisplayName("A deleted card leaves no row")
    void deletedCardLeavesNoRow() {
        final long kept = newCard(deck);
        final long deleted = newCard(deck);
        schedule(kept, 1, TODAY);
        schedule(deleted, 1, TODAY);

        cardRepository.deleteById(deleted);

        assertThat(rowCount(deleted)).isZero();
        assertThat(rowCount(kept)).isEqualTo(1);
    }

    @Test
    @DisplayName("A deleted deck leaves no row of its cards")
    void deletedDeckLeavesNoRow() {
        final long inDeleted = newCard(otherDeck);
        final long kept = newCard(deck);
        schedule(inDeleted, 1, TODAY);
        schedule(kept, 1, TODAY);

        deckRepository.deleteById(otherDeck.getId());

        assertThat(rowCount(inDeleted)).isZero();
        assertThat(rowCount(kept)).isEqualTo(1);
    }

    private long newCard(final Deck target) {
        final Card card = new Card(null, target.getId(), "front " + UUID.randomUUID(), "back");
        cardRepository.save(card);
        return card.getId();
    }

    private void schedule(final long cardId, final int box, final LocalDate due) {
        scheduleRepository.insertPlaceholders(List.of(cardId), TODAY);
        scheduleRepository.update(cardId, new CardSchedule(box, due, 0, 0, TODAY, TODAY));
    }

    private void scheduleIntroduced(final long cardId, final LocalDate introducedOn) {
        scheduleRepository.insertPlaceholders(List.of(cardId), TODAY);
        scheduleRepository.update(cardId, new CardSchedule(1, TODAY, 0, 1, introducedOn, introducedOn));
    }

    private int rowCount(final long... cardIds) {
        int total = 0;
        for (final long cardId : cardIds) {
            final Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM card_schedules WHERE card_id = ?", Integer.class, cardId);
            total += count == null ? 0 : count;
        }
        return total;
    }
}
