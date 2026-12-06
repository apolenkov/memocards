package org.apolenkov.application.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Deck Domain Model Tests")
class DeckTest {

    private static final LocalDateTime PAST = LocalDateTime.of(2000, 1, 1, 12, 0);

    private static Stream<Arguments> modifyingOperations() {
        return Stream.of(
                arguments(named("setTitle", (Consumer<Deck>) d -> d.setTitle("New title"))),
                arguments(named("setDescription", (Consumer<Deck>) d -> d.setDescription("New description"))),
                arguments(named("addCard", (Consumer<Deck>) d -> d.addCard(new Card(5L, 1L, "Q", "A")))),
                arguments(named("removeCard", (Consumer<Deck>)
                        d -> d.removeCard(d.getCards().getFirst()))));
    }

    private static Stream<Arguments> sizeLimits() {
        return Stream.of(
                arguments("title", 120, (BiConsumer<Deck, String>) Deck::setTitle),
                arguments("description", 500, (BiConsumer<Deck, String>) Deck::setDescription));
    }

    private static Deck deckWithOneCard() {
        final Deck deck = new Deck(1L, 2L, "Title", "Description");
        deck.addCard(new Card(10L, 1L, "Front", "Back"));
        return deck;
    }

    @Test
    @DisplayName("Should start empty with creation and modification time set to now")
    void shouldStartEmptyWithTimestampsSetToNow() {
        final LocalDateTime before = LocalDateTime.now();
        final Deck deck = new Deck();
        final LocalDateTime after = LocalDateTime.now();

        assertThat(deck.getId()).isNull();
        assertThat(deck.getUserId()).isZero();
        assertThat(deck.getTitle()).isNull();
        assertThat(deck.getDescription()).isNull();
        assertThat(deck.getCards()).isEmpty();
        assertThat(deck.getCardCount()).isZero();
        assertThat(deck.getCreatedAt()).isBetween(before, after);
        assertThat(deck.getUpdatedAt()).isBetween(before, after);
    }

    @Test
    @DisplayName("Should create unsaved deck with trimmed title and description")
    void shouldCreateDeckWithTrimmedFields() {
        final Deck deck = Deck.create(4L, "  Title  ", "  Description  ");

        assertThat(deck.getId()).isNull();
        assertThat(deck.getUserId()).isEqualTo(4L);
        assertThat(deck.getTitle()).isEqualTo("Title");
        assertThat(deck.getDescription()).isEqualTo("Description");
        assertThat(deck.getCards()).isEmpty();
    }

    @Test
    @DisplayName("Should keep description null when null and empty when blank")
    void shouldKeepDescriptionNullOrEmpty() {
        assertThat(Deck.create(1L, "Title", null).getDescription()).isNull();
        assertThat(Deck.create(1L, "Title", "   ").getDescription()).isEmpty();
        assertThat(new Deck(1L, 1L, "Title", null).getDescription()).isNull();
        assertThat(new Deck(1L, 1L, "Title", "  Text ").getDescription()).isEqualTo("Text");
    }

    @ParameterizedTest(name = "userId {0}")
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    @DisplayName("Should reject non-positive user id")
    void shouldRejectNonPositiveUserId(final long userId) {
        final Deck deck = new Deck(1L, 2L, "Title", null);

        assertThatThrownBy(() -> Deck.create(userId, "Title", null))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must be positive");
        assertThatThrownBy(() -> new Deck(1L, userId, "Title", null))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must be positive");
        assertThatThrownBy(() -> deck.setUserId(userId))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must be positive");
        assertThat(deck.getUserId()).isEqualTo(2L);
    }

    @ParameterizedTest(name = "title [{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n \t"})
    @DisplayName("Should reject missing title and keep the previous one")
    void shouldRejectMissingTitle(final String title) {
        final Deck deck = new Deck(1L, 2L, "Title", null);
        deck.setUpdatedAt(PAST);

        assertThatThrownBy(() -> Deck.create(1L, title, null))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("title is required");
        assertThatThrownBy(() -> new Deck(1L, 1L, title, null))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("title is required");
        assertThatThrownBy(() -> deck.setTitle(title))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("title is required");
        assertThat(deck.getTitle()).isEqualTo("Title");
        assertThat(deck.getUpdatedAt()).isEqualTo(PAST);
    }

    @Test
    @DisplayName("Should check user id before title when creating deck")
    void shouldCheckUserIdBeforeTitle() {
        assertThatThrownBy(() -> Deck.create(0L, null, null)).hasMessage("userId must be positive");
        assertThatThrownBy(() -> Deck.create(1L, null, null)).hasMessage("title is required");
    }

    @Test
    @DisplayName("Should trim title and description on update but keep inner whitespace")
    void shouldTrimOnUpdate() {
        final Deck deck = deckWithOneCard();

        deck.setTitle("  two  words ");
        deck.setDescription("\t Text \n");

        assertThat(deck.getTitle()).isEqualTo("two  words");
        assertThat(deck.getDescription()).isEqualTo("Text");

        deck.setDescription(null);
        assertThat(deck.getDescription()).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("modifyingOperations")
    @DisplayName("Should refresh modification time but keep creation time on content change")
    void shouldRefreshUpdatedAtOnContentChange(final Consumer<Deck> operation) {
        final Deck deck = deckWithOneCard();
        deck.setCreatedAt(PAST);
        deck.setUpdatedAt(PAST);

        operation.accept(deck);

        assertThat(deck.getUpdatedAt()).isAfter(PAST);
        assertThat(deck.getCreatedAt()).isEqualTo(PAST);
    }

    @Test
    @DisplayName("Should not touch modification time when only identifiers or timestamps are set")
    void shouldNotRefreshUpdatedAtOnIdentifierChange() {
        final Deck deck = deckWithOneCard();
        deck.setUpdatedAt(PAST);

        deck.setId(99L);
        deck.setUserId(5L);
        deck.setCreatedAt(PAST.minusDays(1));

        assertThat(deck.getUpdatedAt()).isEqualTo(PAST);
        assertThat(deck.getCreatedAt()).isEqualTo(PAST.minusDays(1));
    }

    @Test
    @DisplayName("Should keep cards in insertion order and move them to this deck")
    void shouldAddCardsInOrderAndAssignDeckId() {
        final Deck deck = new Deck(7L, 1L, "Title", null);
        final Card first = new Card(1L, 99L, "Q1", "A1");
        final Card second = new Card(2L, 98L, "Q2", "A2");

        deck.addCard(first);
        deck.addCard(second);

        assertThat(deck.getCards()).containsExactly(first, second);
        assertThat(deck.getCardCount()).isEqualTo(2);
        assertThat(first.getDeckId()).isEqualTo(7L);
        assertThat(second.getDeckId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("Should reject null card and stay unchanged")
    void shouldRejectNullCard() {
        final Deck deck = deckWithOneCard();
        deck.setUpdatedAt(PAST);

        assertThatThrownBy(() -> deck.addCard(null))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("card is null");

        assertThat(deck.getCardCount()).isEqualTo(1);
        assertThat(deck.getUpdatedAt()).isEqualTo(PAST);
    }

    @Test
    @DisplayName("Should remove card that has the same id even if it is another instance")
    void shouldRemoveCardBySameId() {
        final Deck deck = deckWithOneCard();

        deck.removeCard(new Card(10L, 1L, "Other front", "Other back"));

        assertThat(deck.getCards()).isEmpty();
    }

    @Test
    @DisplayName("Should ignore removal of a card that is not in the deck")
    void shouldIgnoreRemovalOfUnknownCard() {
        final Deck deck = deckWithOneCard();

        deck.removeCard(new Card(999L, 1L, "Q", "A"));
        deck.removeCard(null);

        assertThat(deck.getCards()).extracting(Card::getId).containsExactly(10L);
    }

    @Test
    @DisplayName("Should return read-only live view of cards")
    void shouldReturnReadOnlyLiveViewOfCards() {
        final Deck deck = deckWithOneCard();
        final List<Card> view = deck.getCards();

        final Card extra = new Card(2L, 1L, "Q", "A");

        assertThatThrownBy(() -> view.add(extra)).isExactlyInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(view::clear).isExactlyInstanceOf(UnsupportedOperationException.class);
        assertThat(deck.getCardCount()).isEqualTo(1);

        deck.addCard(extra);
        assertThat(view).hasSize(2);
    }

    @Test
    @DisplayName("Should copy the list given to setCards and replace earlier cards")
    void shouldCopyCardsOnSet() {
        final Deck deck = deckWithOneCard();
        final List<Card> source = new ArrayList<>(List.of(new Card(1L, 1L, "Q1", "A1"), new Card(2L, 1L, "Q2", "A2")));

        deck.setCards(source);
        source.clear();

        assertThat(deck.getCards()).extracting(Card::getId).containsExactly(1L, 2L);

        deck.addCard(new Card(3L, 1L, "Q3", "A3"));
        assertThat(source).isEmpty();
    }

    @Test
    @DisplayName("Should treat null cards list as empty")
    void shouldTreatNullCardsAsEmpty() {
        final Deck deck = deckWithOneCard();

        deck.setCards(null);

        assertThat(deck.getCards()).isEmpty();
        assertThat(deck.getCardCount()).isZero();
        deck.addCard(new Card(1L, 1L, "Q", "A"));
        assertThat(deck.getCardCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should compare decks by id only")
    void shouldCompareById() {
        final Deck deck = new Deck(1L, 1L, "Title", "Description");
        final Deck sameId = new Deck(1L, 2L, "Other", null);
        final Deck otherId = new Deck(2L, 1L, "Title", "Description");

        final Deck sameInstance = deck;
        final Object stranger = "1";
        final Object nothing = null;

        assertThat(deck).isEqualTo(sameInstance).isEqualTo(sameId).hasSameHashCodeAs(sameId);
        assertThat(sameId).isEqualTo(deck);
        assertThat(deck).isNotEqualTo(otherId).isNotEqualTo(stranger).isNotEqualTo(nothing);
        assertThat(deck.hashCode()).isNotEqualTo(otherId.hashCode());

        sameId.setId(3L);
        assertThat(deck).isNotEqualTo(sameId);
    }

    @Test
    @DisplayName("Should print card count instead of the cards in string form")
    void shouldPrintCardCount() {
        final Deck deck = deckWithOneCard();
        deck.setCreatedAt(PAST);
        deck.setUpdatedAt(PAST.plusHours(1));

        assertThat(deck)
                .hasToString("Deck{id=1, userId=2, title='Title', description='Description', cardCount=1,"
                        + " createdAt=2000-01-01T12:00, updatedAt=2000-01-01T13:00}");
    }

    @Test
    @DisplayName("Should pass bean validation when required fields are present")
    void shouldPassBeanValidationForValidDeck() {
        assertThat(violationsOf(deckWithOneCard())).isEmpty();
    }

    @Test
    @DisplayName("Should fail bean validation for deck without title")
    void shouldFailBeanValidationForEmptyDeck() {
        assertThat(violationsOf(new Deck()))
                .singleElement()
                .satisfies(v -> assertThat(v.getPropertyPath()).hasToString("title"));
    }

    @ParameterizedTest(name = "{0} up to {1} characters")
    @MethodSource("sizeLimits")
    @DisplayName("Should accept over-long text in setters and leave the length limit to bean validation")
    void shouldLeaveLengthLimitToBeanValidation(
            final String property, final int max, final BiConsumer<Deck, String> setter) {
        final Deck atLimit = deckWithOneCard();
        setter.accept(atLimit, "A".repeat(max));
        assertThat(violationsOf(atLimit)).isEmpty();

        final Deck overLimit = deckWithOneCard();
        setter.accept(overLimit, "A".repeat(max + 1));
        assertThat(violationsOf(overLimit))
                .singleElement()
                .satisfies(v -> assertThat(v.getPropertyPath()).hasToString(property));
    }

    // The factory is closed after the call; only the violations, which are plain objects, are used afterwards
    private static <T> Set<ConstraintViolation<T>> violationsOf(final T bean) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate(bean);
        }
    }
}
