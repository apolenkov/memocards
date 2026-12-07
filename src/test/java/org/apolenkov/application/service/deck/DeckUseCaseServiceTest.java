package org.apolenkov.application.service.deck;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.validation.Validator;
import java.util.List;
import java.util.Optional;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.apolenkov.application.service.security.DeckAccessGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
@DisplayName("DeckUseCaseService Core Tests")
class DeckUseCaseServiceTest {

    private static final long OWNER_ID = 1L;
    private static final long OTHER_USER_ID = 2L;

    @Mock
    private DeckRepository deckRepository;

    @Mock
    private CardRepository cardRepository;

    @Mock
    private Validator validator;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private UserUseCase userUseCase;

    private DeckUseCaseService deckUseCaseService;

    @BeforeEach
    void setUp() {
        lenient().when(userUseCase.getCurrentUser()).thenReturn(new User(OWNER_ID, "owner@example.com", "Owner"));
        final DeckAccessGuard guard = new DeckAccessGuard(deckRepository, cardRepository, userUseCase);
        deckUseCaseService = new DeckUseCaseService(deckRepository, cardRepository, validator, eventPublisher, guard);
    }

    @Test
    @DisplayName("Should get decks of the current user")
    void shouldGetDecksOfCurrentUser() {
        final List<Deck> expectedDecks = List.of(
                new Deck(1L, OWNER_ID, "Deck 1", "Description 1"), new Deck(2L, OWNER_ID, "Deck 2", "Description 2"));
        when(deckRepository.findByUserId(OWNER_ID)).thenReturn(expectedDecks);

        assertThat(deckUseCaseService.getDecksByUserId(OWNER_ID)).containsExactlyElementsOf(expectedDecks);
    }

    @Test
    @DisplayName("Should refuse to list decks of another user")
    void shouldRefuseDecksOfAnotherUser() {
        assertThatThrownBy(() -> deckUseCaseService.getDecksByUserId(OTHER_USER_ID))
                .isInstanceOf(AccessDeniedException.class);
        verify(deckRepository, never()).findByUserId(OTHER_USER_ID);
    }

    @Test
    @DisplayName("Should get own deck by id")
    void shouldGetOwnDeckById() {
        final Deck deck = new Deck(1L, OWNER_ID, "Test Deck", "Description");
        when(deckRepository.findByIdAndUserId(1L, OWNER_ID)).thenReturn(Optional.of(deck));

        assertThat(deckUseCaseService.getDeckById(1L)).contains(deck);
    }

    @Test
    @DisplayName("Should treat a deck of another user as missing")
    void shouldHideDeckOfAnotherUser() {
        when(deckRepository.findByIdAndUserId(5L, OWNER_ID)).thenReturn(Optional.empty());

        assertThat(deckUseCaseService.getDeckById(5L)).isEmpty();
    }

    @Test
    @DisplayName("Should handle deck not found")
    void shouldHandleDeckNotFound() {
        when(deckRepository.findByIdAndUserId(999L, OWNER_ID)).thenReturn(Optional.empty());

        assertThat(deckUseCaseService.getDeckById(999L)).isEmpty();
    }

    @Test
    @DisplayName("Should create a deck for the current user")
    void shouldCreateNewDeck() {
        final Deck newDeck = new Deck(null, OWNER_ID, "New Deck", "Description");
        final Deck savedDeck = new Deck(1L, OWNER_ID, "New Deck", "Description");
        when(deckRepository.save(newDeck)).thenReturn(savedDeck);

        final Deck result = deckUseCaseService.saveDeck(newDeck);

        assertThat(result.getId()).isEqualTo(1L);
        assertThat(result.getTitle()).isEqualTo("New Deck");
    }

    @Test
    @DisplayName("Should refuse to create a deck for another user")
    void shouldRefuseDeckForAnotherUser() {
        final Deck newDeck = new Deck(null, OTHER_USER_ID, "New Deck", "Description");

        assertThatThrownBy(() -> deckUseCaseService.saveDeck(newDeck)).isInstanceOf(AccessDeniedException.class);
        verify(deckRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should update own deck")
    void shouldUpdateOwnDeck() {
        final Deck existingDeck = new Deck(1L, OWNER_ID, "Updated Title", "Updated Description");
        when(deckRepository.findByIdAndUserId(1L, OWNER_ID)).thenReturn(Optional.of(new Deck(1L, OWNER_ID, "Old", "")));
        when(deckRepository.save(existingDeck)).thenReturn(existingDeck);

        final Deck result = deckUseCaseService.saveDeck(existingDeck);

        assertThat(result.getTitle()).isEqualTo("Updated Title");
        assertThat(result.getDescription()).isEqualTo("Updated Description");
    }

    @Test
    @DisplayName("Should refuse to take over a deck of another user")
    void shouldRefuseUpdateOfForeignDeck() {
        final Deck takeover = new Deck(5L, OWNER_ID, "Mine now", "");
        when(deckRepository.findByIdAndUserId(5L, OWNER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> deckUseCaseService.saveDeck(takeover)).isInstanceOf(AccessDeniedException.class);
        verify(deckRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should delete own deck with its cards")
    void shouldDeleteOwnDeck() {
        when(deckRepository.findByIdAndUserId(1L, OWNER_ID))
                .thenReturn(Optional.of(new Deck(1L, OWNER_ID, "Deck", "")));

        deckUseCaseService.deleteDeck(1L);

        verify(cardRepository).deleteByDeckId(1L);
        verify(deckRepository).deleteById(1L);
    }

    @Test
    @DisplayName("Should refuse to delete a deck of another user")
    void shouldRefuseDeleteOfForeignDeck() {
        when(deckRepository.findByIdAndUserId(5L, OWNER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> deckUseCaseService.deleteDeck(5L)).isInstanceOf(AccessDeniedException.class);
        verify(cardRepository, never()).deleteByDeckId(5L);
        verify(deckRepository, never()).deleteById(5L);
    }
}
