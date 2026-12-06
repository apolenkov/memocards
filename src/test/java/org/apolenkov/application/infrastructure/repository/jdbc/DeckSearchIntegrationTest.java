package org.apolenkov.application.infrastructure.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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

@DisplayName("Deck search integration tests")
class DeckSearchIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeckRepository deckRepository;

    private long userId;

    @BeforeEach
    void setUp() {
        final User user = new User();
        user.setEmail("search-" + UUID.randomUUID() + "@example.com");
        user.setName("search");
        user.setPasswordHash("hashedPassword");
        user.addRole("USER");
        userId = userRepository.save(user).getId();
        deckRepository.save(new Deck(null, userId, "Grammar 100%", "All about percent"));
        deckRepository.save(new Deck(null, userId, "Snake_case words", "Underscore"));
        deckRepository.save(new Deck(null, userId, "Plain deck", "Nothing special"));
    }

    @Test
    @DisplayName("A percent sign in the search text matches itself, not everything")
    void percentIsLiteral() {
        assertThat(titles("%")).containsExactly("Grammar 100%");
        assertThat(titles("100%")).containsExactly("Grammar 100%");
    }

    @Test
    @DisplayName("An underscore in the search text matches itself, not any character")
    void underscoreIsLiteral() {
        assertThat(titles("_")).containsExactly("Snake_case words");
        assertThat(titles("snake_case")).containsExactly("Snake_case words");
    }

    @Test
    @DisplayName("Search stays case-insensitive and also reads the description")
    void searchIsCaseInsensitive() {
        assertThat(titles("PLAIN")).containsExactly("Plain deck");
        assertThat(titles("percent")).containsExactly("Grammar 100%");
    }

    private List<String> titles(final String query) {
        return deckRepository.findByUserIdAndSearch(userId, query).stream()
                .map(Deck::getTitle)
                .toList();
    }
}
