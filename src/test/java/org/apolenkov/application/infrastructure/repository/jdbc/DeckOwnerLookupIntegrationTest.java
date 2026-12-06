package org.apolenkov.application.infrastructure.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Checks on a real database that the owner filter works inside the deck queries.
 */
@DisplayName("Deck owner lookup integration tests")
class DeckOwnerLookupIntegrationTest extends BaseIntegrationTest {

    private static final long MISSING_ID = Long.MAX_VALUE;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeckRepository deckRepository;

    private long ownerId;
    private long otherUserId;
    private long ownDeckId;
    private long secondOwnDeckId;
    private long foreignDeckId;

    @BeforeEach
    void setUp() {
        ownerId = createUser("owner");
        otherUserId = createUser("other");
        ownDeckId = deckRepository.save(new Deck(null, ownerId, "Own", "")).getId();
        secondOwnDeckId =
                deckRepository.save(new Deck(null, ownerId, "Own two", "")).getId();
        foreignDeckId =
                deckRepository.save(new Deck(null, otherUserId, "Foreign", "")).getId();
    }

    @Test
    @DisplayName("findByIdAndUserId returns the deck for its owner")
    void findByIdAndUserIdReturnsOwnDeck() {
        assertThat(deckRepository.findByIdAndUserId(ownDeckId, ownerId)).hasValueSatisfying(deck -> {
            assertThat(deck.getId()).isEqualTo(ownDeckId);
            assertThat(deck.getUserId()).isEqualTo(ownerId);
            assertThat(deck.getTitle()).isEqualTo("Own");
        });
    }

    @Test
    @DisplayName("findByIdAndUserId returns nothing for another user")
    void findByIdAndUserIdHidesForeignDeck() {
        assertThat(deckRepository.findByIdAndUserId(foreignDeckId, ownerId)).isEmpty();
        assertThat(deckRepository.findByIdAndUserId(ownDeckId, otherUserId)).isEmpty();
    }

    @Test
    @DisplayName("findByIdAndUserId returns nothing for a missing id")
    void findByIdAndUserIdMissingId() {
        assertThat(deckRepository.findByIdAndUserId(MISSING_ID, ownerId)).isEmpty();
    }

    @Test
    @DisplayName("findOwnedIds keeps only the ids that belong to the user")
    void findOwnedIdsKeepsOwnedOnly() {
        final Set<Long> owned =
                deckRepository.findOwnedIds(ownerId, List.of(ownDeckId, foreignDeckId, MISSING_ID, secondOwnDeckId));

        assertThat(owned).containsExactlyInAnyOrder(ownDeckId, secondOwnDeckId);
    }

    @Test
    @DisplayName("findOwnedIds returns every id when all of them are owned")
    void findOwnedIdsAllOwned() {
        assertThat(deckRepository.findOwnedIds(ownerId, List.of(ownDeckId, secondOwnDeckId)))
                .containsExactlyInAnyOrder(ownDeckId, secondOwnDeckId);
    }

    @Test
    @DisplayName("findOwnedIds copes with repeated ids")
    void findOwnedIdsRepeatedIds() {
        assertThat(deckRepository.findOwnedIds(ownerId, List.of(ownDeckId, ownDeckId)))
                .containsExactly(ownDeckId);
    }

    @Test
    @DisplayName("findOwnedIds returns nothing for another user")
    void findOwnedIdsOtherUser() {
        assertThat(deckRepository.findOwnedIds(otherUserId, List.of(ownDeckId, secondOwnDeckId)))
                .isEmpty();
    }

    @Test
    @DisplayName("findOwnedIds returns an empty set for an empty or null collection")
    void findOwnedIdsEmptyCollection() {
        assertThat(deckRepository.findOwnedIds(ownerId, List.of())).isEmpty();
        assertThat(deckRepository.findOwnedIds(ownerId, null)).isEmpty();
    }

    private long createUser(final String prefix) {
        final User user = new User();
        user.setEmail(prefix + "-" + UUID.randomUUID() + "@example.com");
        user.setName(prefix);
        user.setPasswordHash("hashedPassword");
        user.addRole("USER");
        return userRepository.save(user).getId();
    }
}
