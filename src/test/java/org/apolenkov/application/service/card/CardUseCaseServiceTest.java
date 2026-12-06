package org.apolenkov.application.service.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.validation.Validator;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.apolenkov.application.service.security.DeckAccessGuard;
import org.apolenkov.application.service.stats.PaginationCountCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
@DisplayName("CardUseCaseService ownership tests")
class CardUseCaseServiceTest {

    private static final long OWNER_ID = 1L;
    private static final long OWN_DECK_ID = 10L;
    private static final long FOREIGN_DECK_ID = 20L;

    @Mock
    private CardRepository cardRepository;

    @Mock
    private DeckRepository deckRepository;

    @Mock
    private Validator validator;

    @Mock
    private PaginationCountCache paginationCountCache;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private UserUseCase userUseCase;

    private CardUseCaseService service;

    @BeforeEach
    void setUp() {
        lenient().when(userUseCase.getCurrentUser()).thenReturn(new User(OWNER_ID, "owner@example.com", "Owner"));
        lenient()
                .when(deckRepository.findById(OWN_DECK_ID))
                .thenReturn(Optional.of(new Deck(OWN_DECK_ID, OWNER_ID, "Own", "")));
        lenient()
                .when(deckRepository.findById(FOREIGN_DECK_ID))
                .thenReturn(Optional.of(new Deck(FOREIGN_DECK_ID, 2L, "Foreign", "")));
        final DeckAccessGuard guard = new DeckAccessGuard(deckRepository, cardRepository, userUseCase);
        service = new CardUseCaseService(cardRepository, validator, paginationCountCache, eventPublisher, guard);
    }

    @Test
    @DisplayName("Should list cards of an own deck")
    void shouldListCardsOfOwnDeck() {
        final List<Card> cards = List.of(new Card(1L, OWN_DECK_ID, "Front", "Back"));
        when(cardRepository.findByDeckId(OWN_DECK_ID)).thenReturn(cards);

        assertThat(service.getCardsByDeckId(OWN_DECK_ID)).isEqualTo(cards);
    }

    @Test
    @DisplayName("Should refuse to list cards of a foreign deck")
    void shouldRefuseCardsOfForeignDeck() {
        assertThatThrownBy(() -> service.getCardsByDeckId(FOREIGN_DECK_ID)).isInstanceOf(AccessDeniedException.class);
        verify(cardRepository, never()).findByDeckId(FOREIGN_DECK_ID);
    }

    @Test
    @DisplayName("Should refuse to add a card to a foreign deck")
    void shouldRefuseCardInForeignDeck() {
        final Card card = new Card(null, FOREIGN_DECK_ID, "Front", "Back");

        assertThatThrownBy(() -> service.saveCard(card)).isInstanceOf(AccessDeniedException.class);
        verify(cardRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should refuse to move a foreign card into an own deck")
    void shouldRefuseMovingForeignCard() {
        when(cardRepository.findById(99L)).thenReturn(Optional.of(new Card(99L, FOREIGN_DECK_ID, "F", "B")));
        final Card moved = new Card(99L, OWN_DECK_ID, "Front", "Back");

        assertThatThrownBy(() -> service.saveCard(moved)).isInstanceOf(AccessDeniedException.class);
        verify(cardRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should save a card in an own deck")
    void shouldSaveCardInOwnDeck() {
        when(validator.validate(any())).thenReturn(Collections.emptySet());
        final Card card = new Card(null, OWN_DECK_ID, "Front", "Back");

        service.saveCard(card);

        verify(cardRepository).save(card);
    }

    @Test
    @DisplayName("Should refuse to delete a card of a foreign deck")
    void shouldRefuseDeleteOfForeignCard() {
        when(cardRepository.findById(99L)).thenReturn(Optional.of(new Card(99L, FOREIGN_DECK_ID, "F", "B")));

        assertThatThrownBy(() -> service.deleteCard(99L)).isInstanceOf(AccessDeniedException.class);
        verify(cardRepository, never()).deleteById(99L);
    }

    @Test
    @DisplayName("Should refuse batch counts that include a foreign deck")
    void shouldRefuseBatchCountWithForeignDeck() {
        when(deckRepository.findByUserId(OWNER_ID)).thenReturn(List.of(new Deck(OWN_DECK_ID, OWNER_ID, "Own", "")));

        final List<Long> deckIds = List.of(OWN_DECK_ID, FOREIGN_DECK_ID);
        assertThatThrownBy(() -> service.countByDeckIds(deckIds)).isInstanceOf(AccessDeniedException.class);
        verify(cardRepository, never()).countByDeckIds(any());
    }
}
