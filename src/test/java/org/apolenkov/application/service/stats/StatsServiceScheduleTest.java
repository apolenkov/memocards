package org.apolenkov.application.service.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.domain.event.ProgressChangedEvent;
import org.apolenkov.application.domain.port.CardScheduleRepository;
import org.apolenkov.application.domain.port.StatsRepository;
import org.apolenkov.application.domain.schedule.CardSchedule;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.service.security.DeckAccessGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

@SuppressWarnings("PMD.ExcessiveImports") // A test of the whole path touches many collaborators
@ExtendWith(MockitoExtension.class)
@DisplayName("StatsService schedule recording tests")
class StatsServiceScheduleTest {

    private static final long DECK_ID = 7L;
    private static final Instant NOW = Instant.parse("2030-03-10T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.ofInstant(NOW, ZoneId.systemDefault());

    @Mock
    private StatsRepository statsRepository;

    @Mock
    private DeckAccessGuard accessGuard;

    @Mock
    private KnownCardsCache knownCardsCache;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private CardScheduleRepository cardScheduleRepository;

    private StatsService service;

    @BeforeEach
    void setUp() {
        lenient().when(statsRepository.findCardDeckIds(anyCollection())).thenAnswer(invocation -> {
            final java.util.Collection<Long> ids = invocation.getArgument(0);
            final Map<Long, Long> decks = new LinkedHashMap<>();
            ids.forEach(id -> decks.put(id, id == 99L ? DECK_ID + 1 : DECK_ID));
            return decks;
        });
        // The clock carries another zone: the service must still use the server zone.
        service = new StatsService(
                statsRepository,
                accessGuard,
                knownCardsCache,
                eventPublisher,
                cardScheduleRepository,
                Clock.fixed(NOW, ZoneOffset.ofHours(-11)));
    }

    private static SessionStatsDto session(final List<Long> known, final List<Long> hard) {
        return SessionStatsDto.builder()
                .deckId(DECK_ID)
                .viewed(5)
                .correct(known == null ? 0 : known.size())
                .hard(hard == null ? 0 : hard.size())
                .sessionDurationMs(1000L)
                .totalAnswerDelayMs(500L)
                .knownCardIdsDelta(known)
                .hardCardIds(hard)
                .build();
    }

    private static CardSchedule row(final int box, final LocalDate introducedOn, final LocalDate lastReviewedOn) {
        return new CardSchedule(box, TODAY.minusDays(1), 0, 3, introducedOn, lastReviewedOn);
    }

    @Test
    @DisplayName("Steps run in the order: counters, placeholders, locked read, updates, with ids ascending")
    void stepsRunInOrderWithAscendingIds() {
        final Map<Long, CardSchedule> rows = new LinkedHashMap<>();
        rows.put(2L, row(2, null, null));
        rows.put(5L, row(1, TODAY.minusDays(9), TODAY.minusDays(1)));
        rows.put(9L, row(3, TODAY.minusDays(9), TODAY.minusDays(1)));
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of());
        when(cardScheduleRepository.findForUpdate(anyCollection())).thenReturn(rows);
        final SessionStatsDto dto = session(List.of(9L, 2L), List.of(5L));

        service.recordSession(dto);

        final InOrder order = inOrder(accessGuard, statsRepository, cardScheduleRepository, eventPublisher);
        order.verify(accessGuard).requireOwnedDeck(DECK_ID);
        order.verify(statsRepository).findCardDeckIds(Set.of(2L, 5L, 9L));
        order.verify(statsRepository).appendSession(dto, TODAY);
        order.verify(cardScheduleRepository).insertPlaceholders(List.of(2L, 5L, 9L), TODAY);
        order.verify(cardScheduleRepository).findForUpdate(List.of(2L, 5L, 9L));
        order.verify(cardScheduleRepository).update(eq(2L), any(CardSchedule.class));
        order.verify(cardScheduleRepository).update(eq(5L), any(CardSchedule.class));
        order.verify(cardScheduleRepository).update(eq(9L), any(CardSchedule.class));
        order.verify(eventPublisher).publishEvent(any(ProgressChangedEvent.class));
    }

    @Test
    @DisplayName("The date of the session comes from the clock bean in the server zone")
    void dateComesFromClockInServerZone() {
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of());
        when(cardScheduleRepository.findForUpdate(anyCollection())).thenReturn(Map.of(1L, row(1, null, null)));

        service.recordSession(session(List.of(1L), null));

        verify(statsRepository).appendSession(any(SessionStatsDto.class), eq(TODAY));
        verify(cardScheduleRepository).insertPlaceholders(anyCollection(), eq(TODAY));
    }

    @Test
    @DisplayName("Deck aggregates receive the date from the clock bean in the server zone")
    void deckAggregatesDateComesFromClockInServerZone() {
        service.getDeckAggregates(List.of(DECK_ID));

        verify(accessGuard).requireOwnedDecks(List.of(DECK_ID));
        verify(statsRepository).getAggregatesForDecks(List.of(DECK_ID), TODAY);
    }

    @Test
    @DisplayName(
            "A card whose placeholder this transaction inserted gets no state: know goes to box 1, introduced today")
    void insertedPlaceholderMeansNoState() {
        final CardSchedule placeholder = new CardSchedule(0, TODAY, 0, 0, null, null);
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of(4L));
        when(cardScheduleRepository.findForUpdate(anyCollection())).thenReturn(Map.of(4L, placeholder));

        service.recordSession(session(List.of(4L), null));

        verify(cardScheduleRepository).update(4L, new CardSchedule(1, TODAY.plusDays(1), 0, 1, TODAY, TODAY));
    }

    @Test
    @DisplayName("A new card answered hard goes to box 0 without a lapse and is introduced today")
    void newCardHard() {
        final CardSchedule placeholder = new CardSchedule(0, TODAY, 0, 0, null, null);
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of(4L));
        when(cardScheduleRepository.findForUpdate(anyCollection())).thenReturn(Map.of(4L, placeholder));

        service.recordSession(session(null, List.of(4L)));

        verify(cardScheduleRepository).update(4L, new CardSchedule(0, TODAY, 0, 1, TODAY, TODAY));
    }

    @Test
    @DisplayName("A card with an existing row keeps its state and introduction day: taken over goes from box 2 to 3")
    void existingRowKeepsIntroducedOn() {
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of());
        when(cardScheduleRepository.findForUpdate(anyCollection()))
                .thenReturn(Map.of(
                        3L, new CardSchedule(2, TODAY.plusDays(4), 0, 0, null, null),
                        8L, new CardSchedule(1, TODAY.minusDays(1), 0, 1, TODAY.minusDays(2), TODAY.minusDays(2))));

        service.recordSession(session(List.of(3L, 8L), null));

        verify(cardScheduleRepository).update(3L, new CardSchedule(3, TODAY.plusDays(7), 0, 1, null, TODAY));
        verify(cardScheduleRepository)
                .update(8L, new CardSchedule(2, TODAY.plusDays(3), 0, 2, TODAY.minusDays(2), TODAY));
    }

    @Test
    @DisplayName("A second know on the day of the last review changes nothing and writes nothing")
    void secondKnowSameDayKeepsState() {
        final CardSchedule reviewedToday = new CardSchedule(3, TODAY.plusDays(7), 0, 4, TODAY.minusDays(9), TODAY);
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of());
        when(cardScheduleRepository.findForUpdate(anyCollection())).thenReturn(Map.of(6L, reviewedToday));

        service.recordSession(session(List.of(6L), null));

        verify(cardScheduleRepository, never()).update(anyLong(), any());
    }

    @Test
    @DisplayName("A card listed twice is applied once per list; know and hard of one card end in box 0")
    void duplicatesAndBothGrades() {
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of());
        when(cardScheduleRepository.findForUpdate(anyCollection()))
                .thenReturn(Map.of(
                        1L, row(2, TODAY.minusDays(9), TODAY.minusDays(1)),
                        2L, row(2, TODAY.minusDays(9), TODAY.minusDays(1))));

        service.recordSession(session(List.of(1L, 1L, 2L), List.of(2L)));

        final ArgumentCaptor<CardSchedule> captor = ArgumentCaptor.forClass(CardSchedule.class);
        verify(cardScheduleRepository).update(eq(1L), captor.capture());
        assertThat(captor.getValue().box()).isEqualTo(3);
        final ArgumentCaptor<CardSchedule> second = ArgumentCaptor.forClass(CardSchedule.class);
        verify(cardScheduleRepository).update(eq(2L), second.capture());
        assertThat(second.getValue().box()).isZero();
        assertThat(second.getValue().dueDate()).isEqualTo(TODAY);
        assertThat(second.getValue().lapses()).isEqualTo(1);
    }

    @Test
    @DisplayName("A card that has no row and was not inserted (deleted meanwhile) is skipped")
    void missingRowIsSkipped() {
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of());
        when(cardScheduleRepository.findForUpdate(anyCollection())).thenReturn(Map.of());

        service.recordSession(session(List.of(1L), null));

        verify(cardScheduleRepository, never()).update(anyLong(), any());
    }

    @Test
    @DisplayName("A foreign card among the known ids is refused and nothing is written")
    void foreignKnownCardIsRefused() {
        final SessionStatsDto dto = session(List.of(1L, 99L), null);

        assertThatThrownBy(() -> service.recordSession(dto)).isInstanceOf(AccessDeniedException.class);

        verify(statsRepository, never()).appendSession(any(), any());
        verifyNoInteractions(cardScheduleRepository);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("A foreign card among the hard ids is refused and nothing is written")
    void foreignHardCardIsRefused() {
        final SessionStatsDto dto = session(List.of(1L), List.of(99L));

        assertThatThrownBy(() -> service.recordSession(dto)).isInstanceOf(AccessDeniedException.class);

        verify(statsRepository, never()).appendSession(any(), any());
        verifyNoInteractions(cardScheduleRepository);
    }

    @Test
    @DisplayName("A null id among the hard ids is refused")
    void nullHardIdIsRefused() {
        final List<Long> hard = new java.util.ArrayList<>();
        hard.add(null);

        final SessionStatsDto dto = session(null, hard);

        assertThatThrownBy(() -> service.recordSession(dto)).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(cardScheduleRepository);
    }

    @Test
    @DisplayName("A session without card ids touches no schedule row")
    void sessionWithoutCardIds() {
        service.recordSession(session(null, null));
        service.recordSession(session(List.of(), List.of()));

        verifyNoInteractions(cardScheduleRepository);
        verify(statsRepository, times(2)).appendSession(any(), eq(TODAY));
    }

    @Test
    @DisplayName("The known flag is not touched by the schedule: no direct flag writes from the service")
    void knownFlagIsLeftToTheCounters() {
        when(cardScheduleRepository.insertPlaceholders(anyCollection(), any())).thenReturn(Set.of(1L));
        when(cardScheduleRepository.findForUpdate(anyCollection()))
                .thenReturn(Map.of(1L, new CardSchedule(0, TODAY, 0, 0, null, null)));

        service.recordSession(session(null, List.of(1L)));

        verify(statsRepository, never()).setCardKnown(anyLong(), anyLong(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    @DisplayName("Resetting the progress also deletes the schedule rows of the deck, in the same call")
    void resetDeletesSchedule() {
        when(accessGuard.requireOwnedDeck(DECK_ID)).thenReturn(new Deck(DECK_ID, 3L, "Deck", ""));
        when(statsRepository.getKnownCardIds(DECK_ID)).thenReturn(Set.of(1L));

        service.resetDeckProgress(DECK_ID);

        final InOrder order = inOrder(statsRepository, cardScheduleRepository, eventPublisher);
        order.verify(statsRepository).resetDeckProgress(DECK_ID);
        order.verify(cardScheduleRepository).deleteByDeck(DECK_ID);
        order.verify(eventPublisher).publishEvent(any(ProgressChangedEvent.class));
    }
}
