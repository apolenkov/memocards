package org.apolenkov.application.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.port.StatsRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Checks on a real database that one user cannot read or change the decks and cards of another.
 */
@DisplayName("Deck ownership integration tests")
class DeckOwnershipIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeckRepository deckRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private DeckUseCase deckUseCase;

    @Autowired
    private CardUseCase cardUseCase;

    @Autowired
    private StatsUseCase statsUseCase;

    @Autowired
    private StatsRepository statsRepository;

    private User intruder;
    private Deck victimDeck;
    private Card victimCard;

    @BeforeEach
    void setUp() {
        final User victim = saveUser("victim");
        intruder = saveUser("intruder");
        victimDeck = deckRepository.save(new Deck(null, victim.getId(), "Victim deck", "Private"));
        victimCard = new Card(null, victimDeck.getId(), "secret", "word");
        cardRepository.save(victimCard);

        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        intruder.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("A foreign deck opened by URL id looks missing")
    void foreignDeckLooksMissing() {
        assertThat(deckUseCase.getDeckById(victimDeck.getId())).isEmpty();
    }

    @Test
    @DisplayName("Foreign cards cannot be listed, counted, edited or deleted")
    void foreignCardsAreProtected() {
        final long deckId = victimDeck.getId();
        final long cardId = victimCard.getId();
        final Card edit = new Card(cardId, deckId, "changed", "changed");

        assertThatThrownBy(() -> cardUseCase.getCardsByDeckId(deckId)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> cardUseCase.countByDeckId(deckId)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> cardUseCase.saveCard(edit)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> cardUseCase.deleteCard(cardId)).isInstanceOf(AccessDeniedException.class);

        assertThat(cardRepository.findById(victimCard.getId()))
                .get()
                .extracting(Card::getFrontText)
                .isEqualTo("secret");
    }

    @Test
    @DisplayName("A foreign deck cannot be taken over or deleted")
    void foreignDeckCannotBeChanged() {
        final long deckId = victimDeck.getId();
        final Deck takeover = new Deck(deckId, intruder.getId(), "Mine", "");

        assertThatThrownBy(() -> deckUseCase.saveDeck(takeover)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> deckUseCase.deleteDeck(deckId)).isInstanceOf(AccessDeniedException.class);

        assertThat(deckRepository.findById(victimDeck.getId()))
                .get()
                .extracting(Deck::getTitle)
                .isEqualTo("Victim deck");
    }

    @Test
    @DisplayName("Progress of a foreign deck cannot be read or changed")
    void foreignProgressIsProtected() {
        final long deckId = victimDeck.getId();

        assertThatThrownBy(() -> statsUseCase.getKnownCardIds(deckId)).isInstanceOf(AccessDeniedException.class);
        final long cardId = victimCard.getId();
        assertThatThrownBy(() -> statsUseCase.toggleCardKnown(deckId, cardId))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> statsUseCase.resetDeckProgress(deckId)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("A session cannot mark a card of another deck as known")
    void sessionCannotMarkForeignCardKnown() {
        final Deck own = deckRepository.save(new Deck(null, intruder.getId(), "Own deck", ""));
        final SessionStatsDto session = SessionStatsDto.builder()
                .deckId(own.getId())
                .viewed(1)
                .correct(1)
                .hard(0)
                .sessionDurationMs(1000L)
                .totalAnswerDelayMs(500L)
                .knownCardIdsDelta(List.of(victimCard.getId()))
                .build();

        assertThatThrownBy(() -> statsUseCase.recordSession(session)).isInstanceOf(AccessDeniedException.class);

        assertThat(statsRepository.getKnownCardIds(own.getId())).isEmpty();
    }

    @Test
    @DisplayName("A session cannot mark a card of another own deck as known")
    void sessionCannotMarkCardOfAnotherOwnDeck() {
        final Deck first = deckRepository.save(new Deck(null, intruder.getId(), "First deck", ""));
        final Deck second = deckRepository.save(new Deck(null, intruder.getId(), "Second deck", ""));
        final Card card = new Card(null, second.getId(), "hola", "hello");
        cardRepository.save(card);
        final SessionStatsDto session = SessionStatsDto.builder()
                .deckId(first.getId())
                .viewed(1)
                .correct(1)
                .hard(0)
                .sessionDurationMs(1000L)
                .totalAnswerDelayMs(500L)
                .knownCardIdsDelta(List.of(card.getId()))
                .build();

        assertThatThrownBy(() -> statsUseCase.recordSession(session)).isInstanceOf(AccessDeniedException.class);

        assertThat(statsRepository.getKnownCardIds(first.getId())).isEmpty();
        assertThat(statsRepository.getKnownCardIds(second.getId())).isEmpty();
    }

    @Test
    @DisplayName("The owner keeps full access to an own deck")
    void ownerKeepsAccess() {
        final Deck own = deckRepository.save(new Deck(null, intruder.getId(), "Own deck", ""));

        assertThat(deckUseCase.getDeckById(own.getId())).isPresent();
        cardUseCase.saveCard(new Card(null, own.getId(), "hola", "hello"));
        assertThat(cardUseCase.getCardsByDeckId(own.getId())).hasSize(1);
    }

    private User saveUser(final String name) {
        final User user = new User();
        user.setEmail(name + "-" + UUID.randomUUID() + "@example.com");
        user.setName(name);
        user.setPasswordHash("hashedPassword");
        user.addRole("USER");
        return userRepository.save(user);
    }
}
