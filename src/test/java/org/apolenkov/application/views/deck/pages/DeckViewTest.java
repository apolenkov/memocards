package org.apolenkov.application.views.deck.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.apolenkov.application.config.ui.UIConfig;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.views.core.exception.EntityNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DeckView deck lookup")
class DeckViewTest {

    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final DeckView view =
            new DeckView(deckUseCase, cardUseCase, mock(StatsUseCase.class), mock(UIConfig.class));

    @Test
    @DisplayName("A deck of another user is not found and its cards are not read")
    void foreignDeckIsNotFound() {
        // The use case hides a deck of another user as an absent one
        when(deckUseCase.getDeckById(9L)).thenReturn(Optional.empty());

        final EntityNotFoundException error =
                catchThrowableOfType(EntityNotFoundException.class, () -> view.setParameter(null, "9"));

        assertThat(error).isNotNull();
        assertThat(error.getEntityId()).isEqualTo("9");
        verifyNoInteractions(cardUseCase);
    }

    @Test
    @DisplayName("A malformed id is not found and its text does not reach the error")
    void malformedIdIsNotFound() {
        final EntityNotFoundException error =
                catchThrowableOfType(EntityNotFoundException.class, () -> view.setParameter(null, "9<script>"));

        assertThat(error).isNotNull();
        assertThat(error.getEntityId()).isEqualTo("invalid-deck-id");
        verifyNoInteractions(deckUseCase);
    }
}
