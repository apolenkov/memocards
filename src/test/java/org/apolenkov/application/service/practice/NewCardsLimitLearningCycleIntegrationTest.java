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
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.port.UserRepository;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Checks the daily limit of new cards offered by a due session. The limit is read from the
 * application properties when the context starts, so this scenario lives in its own test class with
 * its own property source.
 *
 * <p>The services commit their own transactions, so the test deletes the users it creates.</p>
 */
@SuppressWarnings("PMD.ExcessiveImports") // A test of the whole path touches many collaborators
@Import(MutableClockConfiguration.class)
@TestPropertySource(properties = "app.practice.new-cards-per-day=2")
@DisplayName("New cards daily limit integration tests")
class NewCardsLimitLearningCycleIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate DAY = LocalDate.of(2031, 6, 2);

    @Autowired
    private DueSessionService dueSessionService;

    @Autowired
    private StatsUseCase statsUseCase;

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
    @DisplayName("Two new cards a day and the third one after the first two are answered")
    void newCardsLimit() {
        // Day D: only two of the three new cards fit the daily limit.
        assertThat(prepareDueCardIds()).containsExactly(first, second);

        // The user answers both offered new cards.
        answer(List.of(first, second), null);

        // The limit of the day is used up, so no new card is offered again today.
        assertThat(prepareDueCardIds()).isEmpty();

        // The next day the reviewed cards are due and the third new card fits the limit again.
        clock.setDate(DAY.plusDays(1));
        assertThat(prepareDueCardIds()).containsExactly(first, second, third);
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
