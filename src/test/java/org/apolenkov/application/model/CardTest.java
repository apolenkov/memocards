package org.apolenkov.application.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDateTime;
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

@DisplayName("Card Domain Model Tests")
class CardTest {

    private static final LocalDateTime PAST = LocalDateTime.of(2000, 1, 1, 12, 0);

    private static Stream<Arguments> contentSetters() {
        return Stream.of(
                arguments(named("setFrontText", (Consumer<Card>) c -> c.setFrontText("New front"))),
                arguments(named("setBackText", (Consumer<Card>) c -> c.setBackText("New back"))),
                arguments(named("setExample", (Consumer<Card>) c -> c.setExample("New example"))),
                arguments(named("setImageUrl", (Consumer<Card>) c -> c.setImageUrl("https://example.com/a.png"))));
    }

    private static Stream<Arguments> sizeLimits() {
        return Stream.of(
                arguments("frontText", 300, (BiConsumer<Card, String>) Card::setFrontText),
                arguments("backText", 300, (BiConsumer<Card, String>) Card::setBackText),
                arguments("example", 500, (BiConsumer<Card, String>) Card::setExample),
                arguments("imageUrl", 2048, (BiConsumer<Card, String>) Card::setImageUrl));
    }

    private static Card validCard() {
        return new Card(1L, 2L, "Front", "Back");
    }

    @Test
    @DisplayName("Should start empty with creation and modification time set to now")
    void shouldStartEmptyWithTimestampsSetToNow() {
        final LocalDateTime before = LocalDateTime.now();
        final Card card = new Card();
        final LocalDateTime after = LocalDateTime.now();

        assertThat(card.getId()).isNull();
        assertThat(card.getDeckId()).isZero();
        assertThat(card.getFrontText()).isNull();
        assertThat(card.getBackText()).isNull();
        assertThat(card.getExample()).isNull();
        assertThat(card.getImageUrl()).isNull();
        assertThat(card.getCreatedAt()).isBetween(before, after);
        assertThat(card.getUpdatedAt()).isBetween(before, after);
    }

    @Test
    @DisplayName("Should trim front and back text when creating card")
    void shouldTrimTextWhenCreatingCard() {
        final Card card = new Card(7L, 3L, "  Front \t", "\n Back  ");

        assertThat(card.getId()).isEqualTo(7L);
        assertThat(card.getDeckId()).isEqualTo(3L);
        assertThat(card.getFrontText()).isEqualTo("Front");
        assertThat(card.getBackText()).isEqualTo("Back");
        assertThat(card.getExample()).isNull();
    }

    @ParameterizedTest(name = "deckId {0}")
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    @DisplayName("Should reject non-positive deck id")
    void shouldRejectNonPositiveDeckId(final long deckId) {
        final Card card = validCard();

        assertThatThrownBy(() -> new Card(1L, deckId, "Front", "Back"))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("deckId must be positive");
        assertThatThrownBy(() -> card.setDeckId(deckId))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("deckId must be positive");
        assertThat(card.getDeckId()).isEqualTo(2L);
    }

    @ParameterizedTest(name = "front text [{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n \t"})
    @DisplayName("Should reject missing front text and keep the previous one")
    void shouldRejectMissingFrontText(final String text) {
        final Card card = validCard();
        card.setUpdatedAt(PAST);

        assertThatThrownBy(() -> new Card(1L, 1L, text, "Back"))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("frontText is required");
        assertThatThrownBy(() -> card.setFrontText(text))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("frontText is required");
        assertThat(card.getFrontText()).isEqualTo("Front");
        assertThat(card.getUpdatedAt()).isEqualTo(PAST);
    }

    @ParameterizedTest(name = "back text [{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n \t"})
    @DisplayName("Should reject missing back text and keep the previous one")
    void shouldRejectMissingBackText(final String text) {
        final Card card = validCard();
        card.setUpdatedAt(PAST);

        assertThatThrownBy(() -> new Card(1L, 1L, "Front", text))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("backText is required");
        assertThatThrownBy(() -> card.setBackText(text))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("backText is required");
        assertThat(card.getBackText()).isEqualTo("Back");
        assertThat(card.getUpdatedAt()).isEqualTo(PAST);
    }

    @Test
    @DisplayName("Should check deck id before front text and front text before back text")
    void shouldValidateInDeclaredOrder() {
        assertThatThrownBy(() -> new Card(1L, 0L, null, null)).hasMessage("deckId must be positive");
        assertThatThrownBy(() -> new Card(1L, 1L, null, null)).hasMessage("frontText is required");
        assertThatThrownBy(() -> new Card(1L, 1L, "Front", null)).hasMessage("backText is required");
    }

    @Test
    @DisplayName("Should trim text, example and image URL but keep inner whitespace")
    void shouldTrimAllTextFields() {
        final Card card = validCard();

        card.setFrontText("  two  words  ");
        card.setBackText("\tBack\n");
        card.setExample("  Example  ");
        card.setImageUrl("  https://example.com/a.png  ");

        assertThat(card.getFrontText()).isEqualTo("two  words");
        assertThat(card.getBackText()).isEqualTo("Back");
        assertThat(card.getExample()).isEqualTo("Example");
        assertThat(card.getImageUrl()).isEqualTo("https://example.com/a.png");
    }

    @Test
    @DisplayName("Should clear optional fields with null and turn blank into empty string")
    void shouldTreatOptionalFieldsAsNullableAndTrimBlankToEmpty() {
        final Card card = new Card(1L, 1L, "Front", "Back", "Example");
        card.setImageUrl("https://example.com/a.png");

        card.setExample(null);
        card.setImageUrl(null);
        assertThat(card.getExample()).isNull();
        assertThat(card.getImageUrl()).isNull();

        card.setExample("   ");
        card.setImageUrl("  ");
        assertThat(card.getExample()).isEmpty();
        assertThat(card.getImageUrl()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contentSetters")
    @DisplayName("Should refresh modification time but keep creation time on content change")
    void shouldRefreshUpdatedAtOnContentChange(final Consumer<Card> setter) {
        final Card card = validCard();
        card.setCreatedAt(PAST);
        card.setUpdatedAt(PAST);

        setter.accept(card);

        assertThat(card.getUpdatedAt()).isAfter(PAST);
        assertThat(card.getCreatedAt()).isEqualTo(PAST);
    }

    @Test
    @DisplayName("Should not touch modification time when only identifiers or timestamps are set")
    void shouldNotRefreshUpdatedAtOnIdentifierChange() {
        final Card card = validCard();
        card.setUpdatedAt(PAST);

        card.setId(99L);
        card.setDeckId(5L);
        card.setCreatedAt(PAST.minusDays(1));

        assertThat(card.getUpdatedAt()).isEqualTo(PAST);
        assertThat(card.getCreatedAt()).isEqualTo(PAST.minusDays(1));
    }

    @Test
    @DisplayName("Should compare cards by id only")
    void shouldCompareById() {
        final Card card = new Card(1L, 1L, "Front", "Back");
        final Card sameId = new Card(1L, 9L, "Other front", "Other back", "Example");
        final Card otherId = new Card(2L, 1L, "Front", "Back");

        final Card sameInstance = card;
        final Object stranger = "1";
        final Object nothing = null;

        assertThat(card).isEqualTo(sameInstance).isEqualTo(sameId).hasSameHashCodeAs(sameId);
        assertThat(sameId).isEqualTo(card);
        assertThat(card).isNotEqualTo(otherId).isNotEqualTo(stranger).isNotEqualTo(nothing);
        assertThat(card.hashCode()).isNotEqualTo(otherId.hashCode());

        sameId.setId(3L);
        assertThat(card).isNotEqualTo(sameId);
    }

    @Test
    @DisplayName("Should print every field in string form")
    void shouldPrintEveryField() {
        final Card card = new Card(1L, 2L, "Front", "Back", "Example");
        card.setImageUrl("https://example.com/a.png");
        card.setCreatedAt(PAST);
        card.setUpdatedAt(PAST.plusHours(1));

        assertThat(card)
                .hasToString("Card{id=1, deckId=2, frontText='Front', backText='Back', example='Example',"
                        + " imageUrl='https://example.com/a.png', createdAt=2000-01-01T12:00,"
                        + " updatedAt=2000-01-01T13:00}");
    }

    @Test
    @DisplayName("Should pass bean validation when required fields are present")
    void shouldPassBeanValidationForValidCard() {
        assertThat(violationsOf(validCard())).isEmpty();
    }

    @Test
    @DisplayName("Should fail bean validation for card created without text")
    void shouldFailBeanValidationForEmptyCard() {
        assertThat(violationsOf(new Card()))
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactlyInAnyOrder("frontText", "backText");
    }

    @ParameterizedTest(name = "{0} up to {1} characters")
    @MethodSource("sizeLimits")
    @DisplayName("Should accept over-long text in setters and leave the length limit to bean validation")
    void shouldLeaveLengthLimitToBeanValidation(
            final String property, final int max, final BiConsumer<Card, String> setter) {
        final Card atLimit = validCard();
        setter.accept(atLimit, "A".repeat(max));
        assertThat(violationsOf(atLimit)).isEmpty();

        final Card overLimit = validCard();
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
