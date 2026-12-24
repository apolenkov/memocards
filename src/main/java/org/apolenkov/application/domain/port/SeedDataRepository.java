package org.apolenkov.application.domain.port;

import java.util.Collection;
import java.util.List;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.News;
import org.apolenkov.application.model.User;

/**
 * Port for batch writes used by seed data generation.
 * The JDBC adapter implements it; the seed generators depend on this port only.
 */
public interface SeedDataRepository {

    /**
     * Batch inserts users with ON CONFLICT handling for idempotent seed operations.
     *
     * @param users collection of users to insert
     * @return list of saved users with generated IDs
     */
    List<User> batchInsertUsers(Collection<User> users);

    /**
     * Batch inserts decks for seed operations.
     *
     * @param decks collection of decks to insert
     * @return list of saved decks with generated IDs
     */
    List<Deck> batchInsertDecks(Collection<Deck> decks);

    /**
     * Batch inserts cards for seed operations.
     *
     * @param cards collection of cards to insert
     */
    void batchInsertCards(Collection<Card> cards);

    /**
     * Batch inserts news articles for seed operations.
     *
     * @param items collection of news items to insert
     */
    void batchInsertNews(Collection<News> items);
}
