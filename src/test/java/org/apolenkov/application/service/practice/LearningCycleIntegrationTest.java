package org.apolenkov.application.service.practice;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.schedule.CardSchedule;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.apolenkov.application.service.stats.KnownCardsCache;
import org.apolenkov.application.service.stats.PaginationCountCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Walks the whole learning cycle of a deck on a real database: the cards a due session offers on a
 * day, the answers the user records, the schedule they leave and the cards offered on the following
 * days.
 *
 * <p>The services commit their own transactions, so the test deletes the users it creates.</p>
 */
@SuppressWarnings("PMD.ExcessiveImports") // A test of the whole path touches many collaborators
@Import(MutableClockConfiguration.class)
@DisplayName("Learning cycle integration tests")
class LearningCycleIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate DAY = LocalDate.of(2031, 6, 2);

    @Autowired
    private DueSessionService dueSessionService;

    @Autowired
    private StatsUseCase statsUseCase;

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

    // The caches live in a browser session and listen to progress events; a test has no such session.
    @MockitoBean
    private KnownCardsCache knownCardsCache;

    @MockitoBean
    private PaginationCountCache paginationCountCache;

    private User owner;
    private Deck deck;
    private long first;
    private long second;
    private long third;

    @BeforeEach
    void setUp() {
        owner = saveUser("owner");
        deck = deckRepository.save(new Deck(null, owner.getId(), "Deck", ""));
        first = newCard(deck);
        second = newCard(deck);
        third = newCard(deck);
        clock.setDate(DAY);
        signIn(owner);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        jdbcTemplate.update("DELETE FROM users WHERE id = ?", owner.getId());
    }

    @Test
    @DisplayName("A deck goes from new cards through sessions to the schedule of following days")
    void learningCycle() {
        // Day D: all three cards are new and offered in card id order.
        assertThat(prepareDueCardIds()).containsExactly(first, second, third);

        // The user knows A, finds B hard and leaves C unanswered.
        answer(List.of(first), List.of(second));

        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(1, DAY.plusDays(1), 0, 1, DAY, DAY));
        assertThat(scheduleOf(second)).isEqualTo(new CardSchedule(0, DAY, 0, 1, DAY, DAY));
        assertThat(scheduleOfOrNull(third)).isNull();
        assertThat(statsUseCase.getDeckProgressPercent(deck.getId(), 3)).isEqualTo(33);

        // Day D again: B is due today and C is still new, while A is due tomorrow.
        assertThat(prepareDueCardIds()).containsExactly(second, third);

        // Day D+1: due cards come first, oldest due date first (B is due D, A is due D+1), then new C.
        clock.setDate(DAY.plusDays(1));
        assertThat(prepareDueCardIds()).containsExactly(second, first, third);

        // Know on A moves it to box 2, so it is due three days later.
        answer(List.of(first), null);
        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(2, DAY.plusDays(4), 0, 2, DAY, DAY.plusDays(1)));

        // A is not offered before its due date; B (due since D) and the still new C are.
        clock.setDate(DAY.plusDays(2));
        assertThat(prepareDueCardIds()).containsExactly(second, third);
        clock.setDate(DAY.plusDays(3));
        assertThat(prepareDueCardIds()).containsExactly(second, third);

        // On its due date A comes back.
        clock.setDate(DAY.plusDays(4));
        assertThat(prepareDueCardIds()).containsExactly(second, first, third);

        // A final know on every card makes the whole deck known.
        answer(List.of(first, second, third), null);
        assertThat(statsUseCase.getDeckProgressPercent(deck.getId(), 3)).isEqualTo(100);

        // A climbs from box 2 to box 3 (7 days); B climbs from box 0 and the new C enters at box 1 (1 day).
        assertThat(scheduleOf(first)).isEqualTo(new CardSchedule(3, DAY.plusDays(11), 0, 3, DAY, DAY.plusDays(4)));
        assertThat(scheduleOf(second)).isEqualTo(new CardSchedule(1, DAY.plusDays(5), 0, 2, DAY, DAY.plusDays(4)));
        assertThat(scheduleOf(third))
                .isEqualTo(new CardSchedule(1, DAY.plusDays(5), 0, 1, DAY.plusDays(4), DAY.plusDays(4)));
    }

    private List<Long> prepareDueCardIds() {
        return dueSessionService.prepareDueCards(deck.getId()).stream()
                .map(Card::getId)
                .toList();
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
