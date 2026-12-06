package org.apolenkov.application.infrastructure.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.model.FilterOption;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.port.StatsRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for dynamic card filtering.
 * Tests CardQueryBuilder with real PostgreSQL database via TestContainers.
 */
@SpringBootTest
@Transactional
class CardDynamicFilterIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private DeckRepository deckRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StatsRepository statsRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User testUser;
    private Deck testDeck;

    @BeforeEach
    void setUp() {
        // Create test user
        testUser = new User();
        testUser.setEmail("test@example.com");
        testUser.setPasswordHash("password");
        testUser.setName("Test User");
        testUser = userRepository.save(testUser);

        // Create test deck
        testDeck = new Deck();
        testDeck.setUserId(testUser.getId());
        testDeck.setTitle("Test Deck");
        testDeck.setDescription("Test Description");
        testDeck = deckRepository.save(testDeck);

        // Create test cards
        // "apple" - will be marked as KNOWN
        final Card card1 = new Card(null, testDeck.getId(), "apple", "manzana", "I like apples");
        cardRepository.save(card1);

        // "banana" - will be marked as KNOWN
        final Card card2 = new Card(null, testDeck.getId(), "banana", "banana", "Yellow banana");
        cardRepository.save(card2);

        // "cherry" - will remain UNKNOWN
        final Card card3 = new Card(null, testDeck.getId(), "cherry", "cereza", "Red cherry");
        cardRepository.save(card3);

        // "date" - will remain UNKNOWN
        final Card card4 = new Card(null, testDeck.getId(), "date", "dátil", "Sweet date");
        cardRepository.save(card4);

        // "elderberry" - will remain UNKNOWN
        final Card card5 = new Card(null, testDeck.getId(), "elderberry", "saúco", "Dark elderberry");
        cardRepository.save(card5);

        // Mark card1 and card2 as KNOWN
        statsRepository.setCardKnown(testDeck.getId(), card1.getId(), true);
        statsRepository.setCardKnown(testDeck.getId(), card2.getId(), true);
    }

    @Test
    @DisplayName("Should retrieve all cards when no filter applied")
    void testFindAllNoFilter() {
        // Given: No filter (FilterOption.ALL, no search query)
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Retrieving cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.ALL, pageRequest);

        // Then: Should return all 5 cards
        assertThat(result).hasSize(5);
        assertThat(result)
                .extracting(Card::getFrontText)
                .containsExactlyInAnyOrder("apple", "banana", "cherry", "date", "elderberry");
    }

    @ParameterizedTest
    @CsvSource({"ALL,5", "KNOWN_ONLY,2", "UNKNOWN_ONLY,3"})
    @DisplayName("Should count cards with different filters")
    void testCountCardsWithFilter(final FilterOption filterOption, final long expectedCount) {
        // When: Counting cards with filter
        final long count = cardRepository.countCardsWithFilter(testDeck.getId(), null, filterOption);

        // Then: Should count expected number of cards
        assertThat(count).isEqualTo(expectedCount);
    }

    @Test
    @DisplayName("Should retrieve only KNOWN cards")
    void testFindAllKnownOnly() {
        // Given: KNOWN_ONLY filter
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Retrieving known cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.KNOWN_ONLY, pageRequest);

        // Then: Should return only card1 and card2
        assertThat(result).hasSize(2);
        assertThat(result).extracting(Card::getFrontText).containsExactlyInAnyOrder("apple", "banana");
    }

    @Test
    @DisplayName("Should retrieve only UNKNOWN cards")
    void testFindAllUnknownOnly() {
        // Given: UNKNOWN_ONLY filter
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Retrieving unknown cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.UNKNOWN_ONLY, pageRequest);

        // Then: Should return card3, card4, card5
        assertThat(result).hasSize(3);
        assertThat(result).extracting(Card::getFrontText).containsExactlyInAnyOrder("cherry", "date", "elderberry");
    }

    @ParameterizedTest
    @CsvSource({"berry,elderberry", "Red,cherry", "APPLE,apple"})
    @DisplayName("Should search cards by query in all fields (case-insensitive)")
    void testSearchCards(final String searchQuery, final String expectedFrontText) {
        // Given: Search query
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Searching cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), searchQuery, FilterOption.ALL, pageRequest);

        // Then: Should return expected card
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getFrontText()).isEqualTo(expectedFrontText);
    }

    @Test
    @DisplayName("Should count cards matching search query")
    void testCountAllSearchQuery() {
        // Given: Search query "an" (should match "banana" and "manzana")
        // When: Counting matching cards
        final long count = cardRepository.countCardsWithFilter(testDeck.getId(), "an", FilterOption.ALL);

        // Then: Should count 2 cards
        assertThat(count).isEqualTo(2);
    }

    @Test
    @DisplayName("Should combine search query with KNOWN filter")
    void testFindAllSearchWithKnownFilter() {
        // Given: Search query "a" + KNOWN_ONLY filter
        // Should match "apple" and "banana" (both contain "a" and are known)
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Searching known cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), "a", FilterOption.KNOWN_ONLY, pageRequest);

        // Then: Should return apple and banana
        assertThat(result).hasSize(2);
        assertThat(result).extracting(Card::getFrontText).containsExactlyInAnyOrder("apple", "banana");
    }

    @Test
    @DisplayName("Should count cards matching search query with KNOWN filter")
    void testCountAllSearchWithKnownFilter() {
        // Given: Search query "a" + KNOWN_ONLY filter
        // When: Counting matching known cards
        final long count = cardRepository.countCardsWithFilter(testDeck.getId(), "a", FilterOption.KNOWN_ONLY);

        // Then: Should count 2 cards (apple, banana)
        assertThat(count).isEqualTo(2);
    }

    @Test
    @DisplayName("Should combine search query with UNKNOWN filter")
    void testFindAllSearchWithUnknownFilter() {
        // Given: Search query "e" + UNKNOWN_ONLY filter
        // Should match "cherry", "date", "elderberry" (all contain "e" and are unknown)
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Searching unknown cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), "e", FilterOption.UNKNOWN_ONLY, pageRequest);

        // Then: Should return cherry, date, elderberry
        assertThat(result).hasSize(3);
        assertThat(result).extracting(Card::getFrontText).containsExactlyInAnyOrder("cherry", "date", "elderberry");
    }

    @Test
    @DisplayName("Should count cards matching search query with UNKNOWN filter")
    void testCountAllSearchWithUnknownFilter() {
        // Given: Search query "e" + UNKNOWN_ONLY filter (should match cherry, date, elderberry)
        // When: Counting matching unknown cards
        final long count = cardRepository.countCardsWithFilter(testDeck.getId(), "e", FilterOption.UNKNOWN_ONLY);

        // Then: Should count 3 cards (cherry, date, elderberry all contain "e" and are unknown)
        assertThat(count).isEqualTo(3);
    }

    @Test
    @DisplayName("Should return empty list when search query matches no cards")
    void testFindAllNoMatches() {
        // Given: Search query that doesn't match anything
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Searching cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), "xyz123", FilterOption.ALL, pageRequest);

        // Then: Should return empty list
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Should return 0 count when search query matches no cards")
    void testCountAllNoMatches() {
        // Given: Search query that doesn't match anything
        // When: Counting matching cards
        final long count = cardRepository.countCardsWithFilter(testDeck.getId(), "xyz123", FilterOption.ALL);

        // Then: Should return 0
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Should handle pagination correctly")
    void testFindAllPagination() {
        // Given: Request for first 2 cards
        final PageRequest pageRequest = PageRequest.of(0, 2);

        // When: Retrieving first page
        final List<Card> firstPage =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.ALL, pageRequest);

        // Then: Should return 2 cards
        assertThat(firstPage).hasSize(2);

        // When: Retrieving second page
        final PageRequest secondPageRequest = PageRequest.of(1, 2);
        final List<Card> secondPage =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.ALL, secondPageRequest);

        // Then: Should return 2 different cards
        assertThat(secondPage).hasSize(2);
        assertThat(firstPage).doesNotContainAnyElementsOf(secondPage);
    }

    @Test
    @DisplayName("Should handle empty search query as no filter")
    void testFindAllEmptySearchQuery() {
        // Given: Empty search query
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Retrieving cards with empty search
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), "", FilterOption.ALL, pageRequest);

        // Then: Should return all cards (same as no filter)
        assertThat(result).hasSize(5);
    }

    @Test
    @DisplayName("Should return only cards from specified deck")
    void testFindAllOnlyFromSpecifiedDeck() {
        // Given: Another deck with cards
        Deck anotherDeck = new Deck();
        anotherDeck.setUserId(testUser.getId());
        anotherDeck.setTitle("Another Deck");
        anotherDeck.setDescription("Another Description");
        anotherDeck = deckRepository.save(anotherDeck);

        final Card anotherCard = new Card(null, anotherDeck.getId(), "grape", "uva", "Purple grape");
        cardRepository.save(anotherCard);

        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When: Retrieving cards from test deck
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.ALL, pageRequest);

        // Then: Should return only cards from test deck (not "grape")
        assertThat(result).hasSize(5);
        assertThat(result).extracting(Card::getFrontText).doesNotContain("grape");
    }

    @Test
    @DisplayName("Should order cards by created_at DESC")
    void testFindAllOrderedByCreatedAt() {
        // Given: The five cards get distinct creation times, the card with the lowest id the oldest
        final PageRequest pageRequest = PageRequest.of(0, 10);
        final List<Long> idsOldestFirst =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.ALL, pageRequest).stream()
                        .map(Card::getId)
                        .sorted()
                        .toList();
        final LocalDateTime base = LocalDateTime.of(2026, 1, 1, 12, 0);
        for (int i = 0; i < idsOldestFirst.size(); i++) {
            jdbcTemplate.update(
                    "UPDATE cards SET created_at = ? WHERE id = ?",
                    Timestamp.valueOf(base.plusDays(i)),
                    idsOldestFirst.get(i));
        }

        // When: Retrieving cards
        final List<Card> result =
                cardRepository.findCardsWithFilter(testDeck.getId(), null, FilterOption.ALL, pageRequest);

        // Then: The newest card comes first
        assertThat(result).extracting(Card::getId).containsExactlyElementsOf(idsOldestFirst.reversed());
    }

    @Test
    @DisplayName("Should treat % and _ in the search text as plain characters")
    void testSearchWildcardsAreLiteral() {
        // Given: Two cards whose text contains the characters LIKE treats as wildcards
        cardRepository.save(new Card(null, testDeck.getId(), "50% off", "discount", "sale"));
        cardRepository.save(new Card(null, testDeck.getId(), "snake_case", "name", "style"));
        final PageRequest pageRequest = PageRequest.of(0, 10);

        // When / Then: Each character matches only the card that contains it
        assertThat(cardRepository.findCardsWithFilter(testDeck.getId(), "%", FilterOption.ALL, pageRequest))
                .extracting(Card::getFrontText)
                .containsExactly("50% off");
        assertThat(cardRepository.findCardsWithFilter(testDeck.getId(), "_", FilterOption.ALL, pageRequest))
                .extracting(Card::getFrontText)
                .containsExactly("snake_case");
        assertThat(cardRepository.countCardsWithFilter(testDeck.getId(), "%", FilterOption.ALL))
                .isEqualTo(1);
    }
}
