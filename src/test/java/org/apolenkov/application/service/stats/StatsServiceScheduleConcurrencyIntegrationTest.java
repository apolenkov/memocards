package org.apolenkov.application.service.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
import org.apolenkov.application.infrastructure.repository.jdbc.adapter.CardScheduleJdbcAdapter;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Two sessions answer the same cards at the same time, on different days so that the counter rows of the
 * days do not queue them. The first transaction is held between its locked read and its write; the second one
 * reaches its own read meanwhile and has to wait for the row locks of the first.
 */
@Import(MutableClockConfiguration.class)
@SuppressWarnings("PMD.ExcessiveImports") // A test of the whole path touches many collaborators
@DisplayName("Stats service schedule concurrency integration tests")
class StatsServiceScheduleConcurrencyIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate FIRST_DAY = LocalDate.of(2031, 5, 12);
    private static final LocalDate SECOND_DAY = FIRST_DAY.plusDays(1);
    private static final long WAIT_SECONDS = 20;

    @Autowired
    private StatsUseCase statsUseCase;

    @Autowired
    private GatedCardScheduleRepository gatedRepository;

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
    private long low;
    private long high;

    @BeforeEach
    void setUp() {
        owner = saveUser();
        deck = deckRepository.save(new Deck(null, owner.getId(), "Deck", ""));
        low = newCard();
        high = newCard();
        // Both cards were taken over from known_cards: they already have a row in box 2.
        for (final long cardId : List.of(low, high)) {
            jdbcTemplate.update(
                    "INSERT INTO card_schedules (card_id, box, due_date) VALUES (?, 2, ?)", cardId, FIRST_DAY);
        }
    }

    @AfterEach
    void tearDown() {
        gatedRepository.open(null);
        SecurityContextHolder.clearContext();
        jdbcTemplate.update("DELETE FROM users WHERE id = ?", owner.getId());
    }

    @Test
    @DisplayName("Two sessions on the same cards, one know and one hard, apply one after the other")
    void twoSessionsApplyInTurn() throws Exception {
        final RowLockGate gate = new RowLockGate();
        gatedRepository.open(gate);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            clock.setDate(FIRST_DAY);
            final Future<?> knowSession = pool.submit(() -> answer(List.of(low, high), null));
            assertThat(gate.reached.await(WAIT_SECONDS, TimeUnit.SECONDS))
                    .as("the first session holds its row locks")
                    .isTrue();

            clock.setDate(SECOND_DAY);
            final Future<?> hardSession = pool.submit(() -> answer(null, List.of(high, low)));
            await("the second session waits for the row locks of the first")
                    .atMost(Duration.ofSeconds(WAIT_SECONDS))
                    .until(this::someSessionWaitsForALock);

            gate.release.countDown();
            knowSession.get(WAIT_SECONDS, TimeUnit.SECONDS);
            hardSession.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } finally {
            gate.release.countDown();
        }

        // Know first (box 2 to 3), then hard (back to box 0, one lapse), or the other way round.
        final CardSchedule knowThenHard = new CardSchedule(0, SECOND_DAY, 1, 2, null, SECOND_DAY);
        final CardSchedule hardThenKnow = new CardSchedule(1, FIRST_DAY.plusDays(1), 1, 2, null, FIRST_DAY);
        assertThat(rowOf(low)).isIn(knowThenHard, hardThenKnow);
        assertThat(rowOf(high)).isIn(knowThenHard, hardThenKnow);
        assertThat(rowOf(low)).isEqualTo(rowOf(high));
    }

    private void answer(final List<Long> known, final List<Long> hard) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        owner.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        try {
            statsUseCase.recordSession(SessionStatsDto.builder()
                    .deckId(deck.getId())
                    .viewed(2)
                    .correct(known == null ? 0 : known.size())
                    .hard(hard == null ? 0 : hard.size())
                    .sessionDurationMs(1000L)
                    .totalAnswerDelayMs(500L)
                    .knownCardIdsDelta(known)
                    .hardCardIds(hard)
                    .build());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private boolean someSessionWaitsForALock() {
        final Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_locks WHERE NOT granted AND locktype IN ('transactionid', 'tuple')",
                Integer.class);
        return count != null && count > 0;
    }

    private CardSchedule rowOf(final long cardId) {
        return gatedRepository.findForUpdate(List.of(cardId)).get(cardId);
    }

    private long newCard() {
        final Card card = new Card(null, deck.getId(), "front " + UUID.randomUUID(), "back");
        cardRepository.save(card);
        return card.getId();
    }

    private User saveUser() {
        final User user = new User();
        user.setEmail("concurrent-" + UUID.randomUUID() + "@example.com");
        user.setName("concurrent");
        user.setPasswordHash("hashedPassword");
        user.addRole("USER");
        return userRepository.save(user);
    }

    /**
     * The point where the first session is held: after its locked read, before its writes.
     */
    private static final class RowLockGate {
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final AtomicBoolean taken = new AtomicBoolean();
    }

    /**
     * Test wrapper of the schedule adapter: the first locked read after {@code open} waits on the gate.
     */
    static final class GatedCardScheduleRepository implements CardScheduleRepository {

        private final CardScheduleRepository delegate;
        private volatile RowLockGate gate;

        GatedCardScheduleRepository(final CardScheduleRepository delegateValue) {
            this.delegate = delegateValue;
        }

        void open(final RowLockGate gateValue) {
            this.gate = gateValue;
        }

        @Override
        public Set<Long> insertPlaceholders(final Collection<Long> cardIdsAscending, final LocalDate today) {
            return delegate.insertPlaceholders(cardIdsAscending, today);
        }

        @Override
        public Map<Long, CardSchedule> findForUpdate(final Collection<Long> cardIdsAscending) {
            final Map<Long, CardSchedule> rows = delegate.findForUpdate(cardIdsAscending);
            final RowLockGate current = gate;
            if (current != null && current.taken.compareAndSet(false, true)) {
                current.reached.countDown();
                try {
                    if (!current.release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("The gate was not released");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted at the gate", e);
                }
            }
            return rows;
        }

        @Override
        public void update(final long cardId, final CardSchedule schedule) {
            delegate.update(cardId, schedule);
        }

        @Override
        public List<Long> findDueCardIds(final long deckId, final LocalDate today, final int limit) {
            return delegate.findDueCardIds(deckId, today, limit);
        }

        @Override
        public List<Long> findNewCardIds(final long deckId, final int limit) {
            return delegate.findNewCardIds(deckId, limit);
        }

        @Override
        public int countIntroducedOn(final long deckId, final LocalDate date) {
            return delegate.countIntroducedOn(deckId, date);
        }

        @Override
        public void deleteByDeck(final long deckId) {
            delegate.deleteByDeck(deckId);
        }
    }

    /**
     * Puts the gated wrapper in front of the real adapter for this test context.
     */
    @TestConfiguration
    static class RowLockGateConfiguration {

        @Bean
        @Primary
        GatedCardScheduleRepository gatedCardScheduleRepository(final CardScheduleJdbcAdapter adapter) {
            return new GatedCardScheduleRepository(adapter);
        }
    }
}
