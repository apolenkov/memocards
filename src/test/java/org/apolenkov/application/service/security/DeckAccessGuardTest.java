package org.apolenkov.application.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
@DisplayName("DeckAccessGuard owner filter tests")
class DeckAccessGuardTest {

    private static final long OWNER_ID = 1L;
    private static final long OWN_DECK_ID = 10L;
    private static final long SECOND_OWN_DECK_ID = 11L;
    private static final long FOREIGN_DECK_ID = 20L;
    private static final long MISSING_DECK_ID = 30L;
    private static final long CARD_ID = 100L;

    @Mock
    private DeckRepository deckRepository;

    @Mock
    private CardRepository cardRepository;

    @Mock
    private UserUseCase userUseCase;

    private DeckAccessGuard guard;

    @BeforeEach
    void setUp() {
        lenient().when(userUseCase.getCurrentUser()).thenReturn(new User(OWNER_ID, "owner@example.com", "Owner"));
        guard = new DeckAccessGuard(deckRepository, cardRepository, userUseCase);
    }

    @Test
    @DisplayName("Should ask the database for the deck of the current user and load nothing else")
    void shouldFindOwnedDeckInQuery() {
        final Deck deck = new Deck(OWN_DECK_ID, OWNER_ID, "Own", "");
        when(deckRepository.findByIdAndUserId(OWN_DECK_ID, OWNER_ID)).thenReturn(Optional.of(deck));

        assertThat(guard.findOwnedDeck(OWN_DECK_ID)).contains(deck);
        assertThat(guard.requireOwnedDeck(OWN_DECK_ID)).isSameAs(deck);

        verify(deckRepository, never()).findById(anyLong());
        verify(deckRepository, never()).findByUserId(anyLong());
    }

    @Test
    @DisplayName("Should treat a foreign deck as missing without loading it")
    void shouldHideForeignDeck() {
        when(deckRepository.findByIdAndUserId(FOREIGN_DECK_ID, OWNER_ID)).thenReturn(Optional.empty());

        assertThat(guard.findOwnedDeck(FOREIGN_DECK_ID)).isEmpty();
        assertThatThrownBy(() -> guard.requireOwnedDeck(FOREIGN_DECK_ID))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Access denied");
        verify(deckRepository, never()).findById(anyLong());
    }

    @Test
    @DisplayName("Should give the same refusal for a missing deck")
    void shouldRefuseMissingDeck() {
        when(deckRepository.findByIdAndUserId(MISSING_DECK_ID, OWNER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> guard.requireOwnedDeck(MISSING_DECK_ID))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Access denied");
    }

    @Test
    @DisplayName("Should check a collection of decks with one owner query and not load the decks")
    void shouldCheckCollectionInQuery() {
        final List<Long> ids = List.of(OWN_DECK_ID, SECOND_OWN_DECK_ID);
        when(deckRepository.findOwnedIds(OWNER_ID, ids)).thenReturn(Set.of(OWN_DECK_ID, SECOND_OWN_DECK_ID));

        assertThatCode(() -> guard.requireOwnedDecks(ids)).doesNotThrowAnyException();

        verify(deckRepository).findOwnedIds(OWNER_ID, ids);
        verify(deckRepository, never()).findByUserId(anyLong());
        verify(deckRepository, never()).findById(anyLong());
    }

    @Test
    @DisplayName("Should refuse a collection with a foreign or missing deck")
    void shouldRefuseCollectionWithForeignOrMissingDeck() {
        final List<Long> withForeign = List.of(OWN_DECK_ID, FOREIGN_DECK_ID);
        final List<Long> withMissing = List.of(OWN_DECK_ID, MISSING_DECK_ID);
        when(deckRepository.findOwnedIds(OWNER_ID, withForeign)).thenReturn(Set.of(OWN_DECK_ID));
        when(deckRepository.findOwnedIds(OWNER_ID, withMissing)).thenReturn(Set.of(OWN_DECK_ID));

        assertThatThrownBy(() -> guard.requireOwnedDecks(withForeign))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Access denied");
        assertThatThrownBy(() -> guard.requireOwnedDecks(withMissing))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Access denied");
    }

    @Test
    @DisplayName("Should let a null or empty collection pass without any query")
    void shouldPassNullOrEmptyCollection() {
        assertThatCode(() -> guard.requireOwnedDecks(null)).doesNotThrowAnyException();
        assertThatCode(() -> guard.requireOwnedDecks(List.of())).doesNotThrowAnyException();

        verifyNoInteractions(deckRepository);
    }

    @Test
    @DisplayName("Should return a card of an owned deck and accept it only in that deck")
    void shouldAcceptCardOnlyInItsDeck() {
        final Card card = new Card(CARD_ID, OWN_DECK_ID, "Front", "Back", null);
        when(cardRepository.findById(CARD_ID)).thenReturn(Optional.of(card));
        when(deckRepository.findByIdAndUserId(OWN_DECK_ID, OWNER_ID))
                .thenReturn(Optional.of(new Deck(OWN_DECK_ID, OWNER_ID, "Own", "")));

        assertThat(guard.requireOwnedCard(CARD_ID)).isSameAs(card);
        assertThatCode(() -> guard.requireCardInOwnedDeck(OWN_DECK_ID, CARD_ID)).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireCardInOwnedDeck(SECOND_OWN_DECK_ID, CARD_ID))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Should refuse a missing card and a card of a foreign deck")
    void shouldRefuseMissingAndForeignCard() {
        when(cardRepository.findById(CARD_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> guard.requireOwnedCard(CARD_ID)).isInstanceOf(AccessDeniedException.class);

        when(cardRepository.findById(CARD_ID))
                .thenReturn(Optional.of(new Card(CARD_ID, FOREIGN_DECK_ID, "Front", "Back", null)));
        when(deckRepository.findByIdAndUserId(FOREIGN_DECK_ID, OWNER_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> guard.requireOwnedCard(CARD_ID)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Should accept only the id of the signed-in user")
    void shouldAcceptOnlyCurrentUser() {
        final long anotherUserId = OWNER_ID + 1;

        assertThatCode(() -> guard.requireCurrentUser(OWNER_ID)).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireCurrentUser(anotherUserId)).isInstanceOf(AccessDeniedException.class);
    }
}
