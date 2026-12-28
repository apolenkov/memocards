package org.apolenkov.application.service.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.config.MutableClock;
import org.apolenkov.application.config.MutableClockConfiguration;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.CardScheduleRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.port.StatsRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.schedule.CardSchedule;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks on a real database how practice sessions move the schedule of cards.
 * The tests commit their data (the service has its own transaction) and delete the users they created.
 */
@SuppressWarnings("PMD.ExcessiveImports") // A test of the whole path touches many collaborators
@Import(MutableClockConfiguration.class)
@DisplayName("Stats service schedule integration tests")
class StatsServiceScheduleIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate DAY = LocalDate.of(2031, 5, 12);

    @Autowired
    private StatsUseCase statsUseCase;

    @Autowired
    private StatsRepository statsRepository;

    // The caches live in a browser session and listen to progress events; a test has no such session.
    @MockitoBean
    private KnownCardsCache knownCardsCache;

    @MockitoBean
    private PaginationCountCache paginationCountCache;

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

    @Autowired
    private MutableClock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private User owner;
    private User stranger;
    private Deck deck;
    private long first;
    private long second;

    @BeforeEach
    void setUp() {
        owner = saveUser("owner");
        stranger = saveUser("stranger");
        deck = deckRepository.save(new Deck(null, owner.getId(), "Deck", ""));
        first = newCard(deck);
        second = newCard(deck);
        clock.setDate(DAY);
        signIn(owner);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        jdbcTemplate.update("DELETE FROM users WHERE id IN (?, ?)", owner.getId(), stranger.getId());
    }

    @Test
    @DisplayName("A new card answered know goes to box 1, is due tomorrow, introduced today and marked known")
    void newCardKnow() {
        answer(List.of(first), null);

        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(1, DAY.plusDays(1), 0, 1, DAY, DAY));
        assertThat(statsRepository.getKnownCardIds(deck.getId())).containsExactly(first);
        assertThat(scheduleRepository.countIntroducedOn(deck.getId(), DAY)).isEqualTo(1);
        assertThat(statsUseCase.getDeckProgressPercent(deck.getId(), 2)).isEqualTo(50);
    }

    @Test
    @DisplayName("A new card answered hard goes to box 0, is due today, introduced today and not marked known")
    void newCardHard() {
        answer(null, List.of(first));

        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(0, DAY, 0, 1, DAY, DAY));
        assertThat(statsRepository.getKnownCardIds(deck.getId())).isEmpty();
        assertThat(scheduleRepository.countIntroducedOn(deck.getId(), DAY)).isEqualTo(1);
        assertThat(statsUseCase.getDeckProgressPercent(deck.getId(), 2)).isZero();
    }

    @Test
    @DisplayName("Know and hard answers on later days climb the ladder and fall back to box 0")
    void answersMoveTheSchedule() {
        answer(List.of(first), null);
        clock.setDate(DAY.plusDays(1));
        answer(List.of(first), null);
        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(2, DAY.plusDays(4), 0, 2, DAY, DAY.plusDays(1)));

        clock.setDate(DAY.plusDays(4));
        answer(null, List.of(first));

        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(0, DAY.plusDays(4), 1, 3, DAY, DAY.plusDays(4)));
    }

    @Test
    @DisplayName("A repeated session on the same day: know twice keeps the first state")
    void knowTwiceSameDay() {
        answer(List.of(first), null);
        final CardSchedule afterFirst = scheduleOf(first);

        answer(List.of(first), null);

        assertThat(scheduleOf(first)).isEqualTo(afterFirst);
        assertThat(countKnownRows(first)).isEqualTo(1);
    }

    @Test
    @DisplayName("A repeated session on the same day: hard after know applies, know after hard applies")
    void hardAfterKnowAndKnowAfterHardSameDay() {
        answer(List.of(first), null);
        answer(null, List.of(first));
        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(0, DAY, 1, 2, DAY, DAY));

        answer(List.of(first), null);

        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(1, DAY.plusDays(1), 1, 3, DAY, DAY));
    }

    @Test
    @DisplayName("A hard answer on a known card leaves it known and the deck progress as before")
    void hardOnKnownCard() {
        statsUseCase.setCardKnown(deck.getId(), first, true);
        scheduleRepository.insertPlaceholders(List.of(first), DAY);
        scheduleRepository.update(first, new CardSchedule(2, DAY.plusDays(4), 0, 0, null, null));
        final int percentBefore = statsUseCase.getDeckProgressPercent(deck.getId(), 2);

        answer(null, List.of(first));

        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(0, DAY, 1, 1, null, DAY));
        assertThat(statsRepository.getKnownCardIds(deck.getId())).containsExactly(first);
        assertThat(statsUseCase.getDeckProgressPercent(deck.getId(), 2)).isEqualTo(percentBefore);
    }

    @Test
    @DisplayName("A card taken over from known_cards goes from box 2 to box 3 and stays not introduced")
    void takenOverCardKnow() {
        statsUseCase.setCardKnown(deck.getId(), first, true);
        scheduleRepository.insertPlaceholders(List.of(first), DAY);
        scheduleRepository.update(first, new CardSchedule(2, DAY.plusDays(4), 0, 0, null, null));

        answer(List.of(first), null);

        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(3, DAY.plusDays(7), 0, 1, null, DAY));
        assertThat(scheduleRepository.countIntroducedOn(deck.getId(), DAY)).isZero();
    }

    @Test
    @DisplayName("Marking a card known by hand creates no schedule row; unmarking keeps one")
    void manualFlagLeavesScheduleAlone() {
        statsUseCase.setCardKnown(deck.getId(), first, true);
        assertThat(scheduleRepository.findNewCardIds(deck.getId(), 10)).containsExactly(first, second);

        answer(List.of(second), null);
        statsUseCase.setCardKnown(deck.getId(), second, false);

        assertThat(scheduleOf(second).box()).isEqualTo(1);
    }

    @Test
    @DisplayName("A foreign card id among the known cards is refused and changes nothing")
    void foreignKnownCardIsRefused() {
        final Deck foreignDeck = deckRepository.save(new Deck(null, stranger.getId(), "Foreign", ""));
        final long foreignCard = newCard(foreignDeck);

        final List<Long> known = List.of(first, foreignCard);

        assertThatThrownBy(() -> answer(known, null)).isInstanceOf(AccessDeniedException.class);

        assertNothingChanged(foreignCard);
    }

    @Test
    @DisplayName("A foreign card id among the hard cards is refused and changes nothing")
    void foreignHardCardIsRefused() {
        final Deck foreignDeck = deckRepository.save(new Deck(null, stranger.getId(), "Foreign", ""));
        final long foreignCard = newCard(foreignDeck);

        final List<Long> known = List.of(first);
        final List<Long> hard = List.of(foreignCard);

        assertThatThrownBy(() -> answer(known, hard)).isInstanceOf(AccessDeniedException.class);

        assertNothingChanged(foreignCard);
    }

    @Test
    @DisplayName("A card of another own deck among the hard cards is refused")
    void cardOfAnotherOwnDeckIsRefused() {
        final Deck other = deckRepository.save(new Deck(null, owner.getId(), "Other", ""));
        final long otherCard = newCard(other);

        final List<Long> hard = List.of(otherCard);

        assertThatThrownBy(() -> answer(null, hard)).isInstanceOf(AccessDeniedException.class);

        assertThat(scheduleRepository.findNewCardIds(other.getId(), 10)).containsExactly(otherCard);
    }

    @Test
    @DisplayName("Resetting the progress deletes the schedule of the deck and the cards are new again")
    void resetMakesCardsNewAgain() {
        final Deck other = deckRepository.save(new Deck(null, owner.getId(), "Other", ""));
        final long otherCard = newCard(other);
        answer(List.of(first), List.of(second));
        statsUseCase.setCardKnown(other.getId(), otherCard, true);
        signIn(owner);
        final SessionStatsDto otherSession = SessionStatsDto.builder()
                .deckId(other.getId())
                .viewed(1)
                .correct(1)
                .sessionDurationMs(1L)
                .totalAnswerDelayMs(1L)
                .knownCardIdsDelta(List.of(otherCard))
                .build();
        statsUseCase.recordSession(otherSession);
        assertThat(scheduleRepository.findNewCardIds(deck.getId(), 10)).isEmpty();

        statsUseCase.resetDeckProgress(deck.getId());

        assertThat(scheduleRepository.findNewCardIds(deck.getId(), 10)).containsExactly(first, second);
        assertThat(scheduleRepository.countIntroducedOn(deck.getId(), DAY)).isZero();
        assertThat(scheduleRepository.findDueCardIds(deck.getId(), DAY.plusDays(500), 10))
                .isEmpty();
        assertThat(statsRepository.getKnownCardIds(deck.getId())).isEmpty();
        assertThat(scheduleOfOrNull(otherCard)).isNotNull();
    }

    @Test
    @DisplayName("A deleted card does not discard the remaining answer")
    void deletedCardKeepsOtherAnswer() {
        final SessionStatsDto attempt = SessionStatsDto.builder()
                .deckId(deck.getId())
                .viewed(2)
                .correct(1)
                .hard(1)
                .knownCardIdsDelta(List.of(first))
                .hardCardIds(List.of(second))
                .build();
        jdbcTemplate.update("DELETE FROM cards WHERE id = ?", second);

        statsUseCase.recordSession(attempt);

        assertThat(statsRepository.getKnownCardIds(deck.getId())).containsExactly(first);
        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(1, DAY.plusDays(1), 0, 1, DAY, DAY));
        assertThat(scheduleOfOrNull(second)).isNull();
        final var totals = statsUseCase.getDeckAggregates(List.of(deck.getId())).get(deck.getId());
        assertThat(totals.sessionsAll()).isEqualTo(1);
        assertThat(totals.viewedAll()).isEqualTo(1);
        assertThat(totals.correctAll()).isEqualTo(1);
        assertThat(totals.hardAll()).isZero();
    }

    @Test
    @DisplayName("A rolled-back attempt can be retried")
    void retryAfterRollback() {
        final SessionStatsDto attempt = SessionStatsDto.builder()
                .deckId(deck.getId())
                .viewed(1)
                .correct(1)
                .knownCardIdsDelta(List.of(first))
                .build();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            statsUseCase.recordSession(attempt);
            status.setRollbackOnly();
        });
        assertThat(scheduleOfOrNull(first)).isNull();

        statsUseCase.recordSession(attempt);

        final var totals = statsUseCase.getDeckAggregates(List.of(deck.getId())).get(deck.getId());
        assertThat(totals.sessionsAll()).isEqualTo(1);
        assertThat(totals.viewedAll()).isEqualTo(1);
        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(1, DAY.plusDays(1), 0, 1, DAY, DAY));
    }

    @Test
    @DisplayName("When all answered cards have been deleted, no statistics or schedule is written")
    void allDeleted() {
        jdbcTemplate.update("DELETE FROM cards WHERE id IN (?, ?)", first, second);
        answer(List.of(first), List.of(second));
        final var totals = statsUseCase.getDeckAggregates(List.of(deck.getId())).get(deck.getId());
        assertThat(totals.sessionsAll()).isZero();
        assertThat(totals.viewedAll()).isZero();
        assertThat(statsRepository.getKnownCardIds(deck.getId())).isEmpty();
        assertThat(scheduleOfOrNull(first)).isNull();
        assertThat(scheduleOfOrNull(second)).isNull();
    }

    private void assertNothingChanged(final long foreignCard) {
        assertThat(scheduleOfOrNull(first)).isNull();
        assertThat(scheduleOfOrNull(foreignCard)).isNull();
        assertThat(statsRepository.getKnownCardIds(deck.getId())).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM deck_daily_stats WHERE deck_id = ?", Integer.class, deck.getId()))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM known_cards WHERE card_id = ?", Integer.class, foreignCard))
                .isZero();
    }

    private void answer(final List<Long> known, final List<Long> hard) {
        final int knownCount = known == null ? 0 : known.size();
        final int hardCount = hard == null ? 0 : hard.size();
        statsUseCase.recordSession(SessionStatsDto.builder()
                .deckId(deck.getId())
                .viewed(Math.max(1, knownCount + hardCount))
                .correct(knownCount)
                .hard(hardCount)
                .sessionDurationMs(1000L)
                .totalAnswerDelayMs(500L)
                .knownCardIdsDelta(known)
                .hardCardIds(hard)
                .build());
    }

    private CardSchedule scheduleOf(final long cardId) {
        final CardSchedule schedule = scheduleOfOrNull(cardId);
        assertThat(schedule).as("schedule row of card %d", cardId).isNotNull();
        return schedule;
    }

    private CardSchedule scheduleOfOrNull(final long cardId) {
        return scheduleRepository.findForUpdate(List.of(cardId)).get(cardId);
    }

    private int countKnownRows(final long cardId) {
        final Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM known_cards WHERE card_id = ?", Integer.class, cardId);
        return count == null ? 0 : count;
    }

    private long newCard(final Deck target) {
        final Card card = new Card(null, target.getId(), "front " + UUID.randomUUID(), "back");
        cardRepository.save(card);
        return card.getId();
    }

    private User saveUser(final String name) {
        final User user = new User();
        user.setEmail(name + "-" + UUID.randomUUID() + "@example.com");
        user.setName(name);
        user.setPasswordHash("hashedPassword");
        user.addRole("USER");
        return userRepository.save(user);
    }

    private static void signIn(final User user) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        user.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
