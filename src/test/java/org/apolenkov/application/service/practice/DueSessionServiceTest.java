package org.apolenkov.application.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;
import org.apolenkov.application.domain.port.CardScheduleRepository;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.service.security.DeckAccessGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
@DisplayName("DueSessionService Tests")
class DueSessionServiceTest {

    private static final long DECK_ID = 7L;
    private static final int MAX_DUE = 50;
    private static final int NEW_PER_DAY = 10;
    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.systemDefault());
    private static final LocalDate TODAY = LocalDate.ofInstant(NOW, ZoneId.systemDefault());

    @Mock
    private CardScheduleRepository scheduleRepository;

    @Mock
    private CardUseCase cardUseCase;

    @Mock
    private DeckAccessGuard accessGuard;

    private DueSessionService service;

    @BeforeEach
    void setUp() {
        service = createService(MAX_DUE, NEW_PER_DAY);
    }

    private DueSessionService createService(final int maxDue, final int newPerDay) {
        return new DueSessionService(scheduleRepository, cardUseCase, accessGuard, CLOCK, maxDue, newPerDay);
    }

    private static Card card(final long cardId) {
        return new Card(cardId, DECK_ID, "front " + cardId, "back " + cardId);
    }

    private static List<Card> cards(final long... ids) {
        return Arrays.stream(ids).mapToObj(DueSessionServiceTest::card).toList();
    }

    private static List<Long> idsOf(final List<Card> cards) {
        return cards.stream().map(Card::getId).toList();
    }

    @Test
    @DisplayName("Should list due cards before new cards")
    void shouldListDueCardsBeforeNewCards() {
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(1, 2, 3, 4));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of(3L, 4L));
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(0);
        when(scheduleRepository.findNewCardIds(DECK_ID, NEW_PER_DAY)).thenReturn(List.of(1L, 2L));

        assertThat(idsOf(service.prepareDueCards(DECK_ID))).containsExactly(3L, 4L, 1L, 2L);
    }

    @Test
    @DisplayName("Should omit missing cards without disturbing due and new ordering")
    void shouldOmitMissingCardsWithoutDisturbingOrder() {
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(1, 3, 4));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of(3L, 99L, 4L));
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(0);
        when(scheduleRepository.findNewCardIds(DECK_ID, NEW_PER_DAY)).thenReturn(List.of(98L, 1L));

        assertThat(idsOf(service.prepareDueCards(DECK_ID))).containsExactly(3L, 4L, 1L);
    }

    @Test
    @DisplayName("Should keep the order of the repository, without shuffle")
    void shouldKeepOrderOfRepository() {
        final long[] dueOrder = {42, 5, 31, 8, 19, 2, 77, 11, 60, 3, 25, 14};
        final long[] newOrder = {90, 91, 95, 99};
        when(cardUseCase.getCardsByDeckId(DECK_ID))
                .thenReturn(cards(LongStream.concat(LongStream.of(newOrder), LongStream.of(dueOrder))
                        .toArray()));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE))
                .thenReturn(Arrays.stream(dueOrder).boxed().toList());
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(0);
        when(scheduleRepository.findNewCardIds(DECK_ID, NEW_PER_DAY))
                .thenReturn(Arrays.stream(newOrder).boxed().toList());

        assertThat(idsOf(service.prepareDueCards(DECK_ID)))
                .containsExactly(42L, 5L, 31L, 8L, 19L, 2L, 77L, 11L, 60L, 3L, 25L, 14L, 90L, 91L, 95L, 99L);
    }

    @Test
    @DisplayName("Should not cut the session to the default session size")
    void shouldNotCutToDefaultSessionSize() {
        final long[] ids = LongStream.rangeClosed(1, 25).toArray();
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(ids));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE))
                .thenReturn(Arrays.stream(ids).boxed().toList());
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(NEW_PER_DAY);

        assertThat(service.prepareDueCards(DECK_ID)).hasSize(25);
    }

    @Test
    @DisplayName("Should ask the repository for at most max-due cards")
    void shouldCapDueCardsAtMaxDue() {
        final DueSessionService capped = createService(2, NEW_PER_DAY);
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(1, 2, 3));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, 2)).thenReturn(List.of(1L, 2L));
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(NEW_PER_DAY);

        assertThat(idsOf(capped.prepareDueCards(DECK_ID))).containsExactly(1L, 2L);
        verify(scheduleRepository).findDueCardIds(DECK_ID, TODAY, 2);
    }

    @Test
    @DisplayName("Should ask for the new cards that the daily limit still allows")
    void shouldSubtractIntroducedTodayFromDailyLimit() {
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(1, 2, 3));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of());
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(7);
        when(scheduleRepository.findNewCardIds(DECK_ID, 3)).thenReturn(List.of(1L, 2L, 3L));

        assertThat(idsOf(service.prepareDueCards(DECK_ID))).containsExactly(1L, 2L, 3L);
        verify(scheduleRepository).findNewCardIds(DECK_ID, 3);
    }

    @Test
    @DisplayName("Should add no new cards once the daily limit is used up")
    void shouldAddNoNewCardsWhenLimitUsedUp() {
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(1, 2));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of(1L));
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(NEW_PER_DAY);

        assertThat(idsOf(service.prepareDueCards(DECK_ID))).containsExactly(1L);
        verify(scheduleRepository, never()).findNewCardIds(anyLong(), anyInt());
    }

    @Test
    @DisplayName("Should not go below zero when more cards than the limit were introduced")
    void shouldNotGoBelowZeroNewCards() {
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of());
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(NEW_PER_DAY + 5);

        assertThat(service.prepareDueCards(DECK_ID)).isEmpty();
        verify(scheduleRepository, never()).findNewCardIds(anyLong(), anyInt());
    }

    @Test
    @DisplayName("Should count the introduced cards per deck, not per user")
    void shouldCountIntroducedCardsPerDeck() {
        final long otherDeckId = 99L;
        when(scheduleRepository.findDueCardIds(otherDeckId, TODAY, MAX_DUE)).thenReturn(List.of());
        when(scheduleRepository.countIntroducedOn(otherDeckId, TODAY)).thenReturn(4);
        when(scheduleRepository.findNewCardIds(otherDeckId, NEW_PER_DAY - 4)).thenReturn(List.of());

        assertThat(service.prepareDueCards(otherDeckId)).isEmpty();
        verify(scheduleRepository).countIntroducedOn(otherDeckId, TODAY);
        verify(scheduleRepository, never()).countIntroducedOn(DECK_ID, TODAY);
    }

    @Test
    @DisplayName("Should not let due cards use up the daily limit of new cards")
    void shouldNotSpendLimitOnDueCards() {
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(1, 2, 3, 4, 5, 6));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of(1L, 2L, 3L, 4L));
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(0);
        when(scheduleRepository.findNewCardIds(DECK_ID, NEW_PER_DAY)).thenReturn(List.of(5L, 6L));

        assertThat(idsOf(service.prepareDueCards(DECK_ID))).containsExactly(1L, 2L, 3L, 4L, 5L, 6L);
        verify(scheduleRepository).findNewCardIds(DECK_ID, NEW_PER_DAY);
    }

    @Test
    @DisplayName("Should offer due cards of a deck in which every card is known")
    void shouldOfferDueCardsOfDeckWithAllCardsKnown() {
        // The known flag is not read at all: a known card with a schedule row is due like any other
        when(cardUseCase.getCardsByDeckId(DECK_ID)).thenReturn(cards(1, 2, 3));
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of(2L, 3L));
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(0);
        when(scheduleRepository.findNewCardIds(DECK_ID, NEW_PER_DAY)).thenReturn(List.of());

        assertThat(idsOf(service.prepareDueCards(DECK_ID))).containsExactly(2L, 3L);
    }

    @Test
    @DisplayName("Should return an empty list when nothing is due and no card is new")
    void shouldReturnEmptyListWhenNothingToPractice() {
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of());
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(0);
        when(scheduleRepository.findNewCardIds(DECK_ID, NEW_PER_DAY)).thenReturn(List.of());

        assertThat(service.prepareDueCards(DECK_ID)).isEmpty();
    }

    @Test
    @DisplayName("Should use the date of the clock in the server zone")
    void shouldUseDateOfClock() {
        when(scheduleRepository.findDueCardIds(DECK_ID, TODAY, MAX_DUE)).thenReturn(List.of());
        when(scheduleRepository.countIntroducedOn(DECK_ID, TODAY)).thenReturn(0);
        when(scheduleRepository.findNewCardIds(DECK_ID, NEW_PER_DAY)).thenReturn(List.of());

        service.prepareDueCards(DECK_ID);

        verify(scheduleRepository).findDueCardIds(DECK_ID, TODAY, MAX_DUE);
        verify(scheduleRepository).countIntroducedOn(DECK_ID, TODAY);
    }

    @Test
    @DisplayName("Should refuse a deck of another user and read nothing")
    void shouldRefuseForeignDeck() {
        when(accessGuard.requireOwnedDeck(DECK_ID)).thenThrow(new AccessDeniedException("denied"));

        assertThatThrownBy(() -> service.prepareDueCards(DECK_ID)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(scheduleRepository, cardUseCase);
    }
}
