package org.apolenkov.application.service.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.stream.Stream;
import org.apolenkov.application.domain.event.DeckModifiedEvent;
import org.apolenkov.application.domain.event.ProgressChangedEvent;
import org.apolenkov.application.domain.model.FilterOption;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.service.stats.metrics.CacheMetricsCollector;
import org.apolenkov.application.testsupport.AfterCommitHarness;
import org.apolenkov.application.views.deck.cache.UserDecksCache;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;

/**
 * The caches drop entries when a service publishes an event. A listener that runs before the commit lets another
 * request load the old data again between the invalidation and the commit, and keeps it until the next event or the
 * TTL. These tests publish the events inside a transaction and look at the cache before and after the commit.
 */
@DisplayName("Cache invalidation listeners")
class CacheInvalidationAfterCommitTest {

    private static final long DECK_ID = 7L;
    private static final long USER_ID = 3L;

    /**
     * One cache, how to fill it, how many entries it holds, and an event that must empty it.
     *
     * @param name label shown in the test report
     * @param cache the cache under test
     * @param fill puts one entry into the cache
     * @param size counts the entries in the cache
     * @param event the event that must empty the cache after the commit
     */
    private record Subject(String name, Object cache, Runnable fill, IntSupplier size, ApplicationEvent event) {

        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Subject> subjects() {
        final KnownCardsCache known = new KnownCardsCache();
        final PaginationCountCache counts =
                new PaginationCountCache(mock(ApplicationEventPublisher.class), mock(CacheMetricsCollector.class));
        final PaginationCountCache countsOfDeck =
                new PaginationCountCache(mock(ApplicationEventPublisher.class), mock(CacheMetricsCollector.class));
        final UserDecksCache decks = new UserDecksCache();
        return Stream.of(
                new Subject(
                        "known cards, progress changed",
                        known,
                        () -> known.getKnownCards(DECK_ID, () -> Set.of(1L, 2L)),
                        () -> known.getStats().size(),
                        new ProgressChangedEvent("test", DECK_ID)),
                new Subject(
                        "counts, progress changed",
                        counts,
                        () -> counts.getCount(DECK_ID, "", FilterOption.KNOWN_ONLY, () -> 5L),
                        () -> counts.getStats().size(),
                        new ProgressChangedEvent("test", DECK_ID)),
                new Subject(
                        "counts, deck modified",
                        countsOfDeck,
                        () -> countsOfDeck.getCount(DECK_ID, "", FilterOption.ALL, () -> 5L),
                        () -> countsOfDeck.getStats().size(),
                        new DeckModifiedEvent("test", USER_ID, DECK_ID, DeckModifiedEvent.ModificationType.DELETED)),
                new Subject(
                        "user decks, deck modified",
                        decks,
                        () -> decks.getDecks(USER_ID, () -> List.of(new Deck(DECK_ID, USER_ID, "Deck", "Description"))),
                        () -> decks.getStats().size(),
                        new DeckModifiedEvent("test", USER_ID, DECK_ID, DeckModifiedEvent.ModificationType.DELETED)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("subjects")
    @DisplayName("Keeps the entry while the transaction is open and drops it after the commit")
    void shouldDropEntryOnlyAfterCommit(final Subject subject) {
        try (AfterCommitHarness harness = new AfterCommitHarness(subject.cache())) {
            subject.fill().run();
            assertThat(subject.size().getAsInt()).as("before the event").isEqualTo(1);

            harness.inTransaction(() -> {
                harness.publish(subject.event());
                assertThat(subject.size().getAsInt())
                        .as("inside the transaction")
                        .isEqualTo(1);
            });

            assertThat(subject.size().getAsInt()).as("after the commit").isZero();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("subjects")
    @DisplayName("Keeps the entry when the transaction rolls back")
    void shouldKeepEntryWhenTransactionRollsBack(final Subject subject) {
        try (AfterCommitHarness harness = new AfterCommitHarness(subject.cache())) {
            subject.fill().run();

            harness.inTransactionThatRollsBack(() -> harness.publish(subject.event()));

            assertThat(subject.size().getAsInt()).isEqualTo(1);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("subjects")
    @DisplayName("Drops the entry at once when no transaction is running")
    void shouldDropEntryAtOnceWithoutTransaction(final Subject subject) {
        try (AfterCommitHarness harness = new AfterCommitHarness(subject.cache())) {
            subject.fill().run();

            harness.publish(subject.event());

            assertThat(subject.size().getAsInt()).isZero();
        }
    }
}
