package org.apolenkov.application.browser;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.regex.Pattern;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.config.CustomPostgreSQLContainer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Walks the learner flow in a real browser and verifies the persisted session independently.
 * The application runs with the production frontend on the demo data that {@code make demo} shows.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "server.address=127.0.0.1",
            "spring.main.web-application-type=servlet",
            "vaadin.launch-browser=false",
            "vaadin.productionMode=true",
            "app.seed.demo.enabled=true",
            "app.seed.demo.user-password=" + LearnerFlowBrowserTest.DEMO_PASSWORD,
            "app.seed.demo.admin-password=" + LearnerFlowBrowserTest.DEMO_PASSWORD
        })
@DisplayName("Learner flow in a browser")
class LearnerFlowBrowserTest extends BaseIntegrationTest {

    static final String DEMO_PASSWORD = "browser-test-only";

    private static final String DEMO_USER = "user@example.com";
    private static final String DECK_TITLE = "English Basics";
    private static final int DECK_SIZE = 5;

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("A learner completes a due session and its results are persisted")
    void learnerCompletesDueSessionAndPersistsResults() throws SQLException {
        final DeckStats before = readStats();
        try (Playwright playwright = Playwright.create();
                Browser browser = playwright.chromium().launch();
                BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                        .setBaseURL("http://127.0.0.1:" + port)
                        .setLocale("en-US"));
                Page page = context.newPage()) {
            signIn(page);
            startDueSession(page, before.deckId());
            answerEveryCard(page);
            checkSummary(page);
            final DeckStats after = readStats();
            assertEquals(before.deckId(), after.deckId(), "the same learner owns the practiced deck");
            assertEquals(
                    new Counts(5, 4, 1),
                    after.counts().minus(before.counts()),
                    "summary verified (Correct: 4/5 Hard: 1); persisted viewed/correct/hard");
        }
    }

    private static void signIn(final Page page) {
        page.navigate("/login");
        page.getByLabel("Email", new Page.GetByLabelOptions().setExact(true)).fill(DEMO_USER);
        page.getByLabel("Password", new Page.GetByLabelOptions().setExact(true)).fill(DEMO_PASSWORD);
        button(page, "Log in").click();
        assertThat(page).not().hasURL(Pattern.compile("/login"));
    }

    private static void startDueSession(final Page page, final long deckId) {
        page.navigate("/decks");
        page.getByRole(
                        AriaRole.HEADING,
                        new Page.GetByRoleOptions()
                                .setName(DECK_TITLE + " (" + DECK_SIZE + ")")
                                .setExact(true))
                .click();
        assertThat(page).hasURL(Pattern.compile("/deck/" + deckId + "$"));
        assertThat(page.getByRole(
                        AriaRole.HEADING,
                        new Page.GetByRoleOptions().setName(DECK_TITLE).setExact(true)))
                .isVisible();
        button(page, "Practice due cards").click();
        assertThat(page).hasURL(Pattern.compile("/practice/" + deckId + "\\?mode=due$"));
        assertThat(page.getByRole(
                        AriaRole.HEADING,
                        new Page.GetByRoleOptions().setName("Practice").setExact(true)))
                .isVisible();
    }

    // The first card is answered "Hard" and the others "Know", so the summary has both numbers to show
    private static void answerEveryCard(final Page page) {
        for (int card = 1; card <= DECK_SIZE; card++) {
            assertThat(page.getByText("Card " + card + " of " + DECK_SIZE)).isVisible();
            button(page, "Show answer").click();
            button(page, card == 1 ? "Hard" : "Know").click();
        }
    }

    private static void checkSummary(final Page page) {
        assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(1)))
                .hasText("Session complete — Deck: " + DECK_TITLE);
        assertThat(page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(3)))
                .hasText("Correct: 4/5 Hard: 1");
        assertThat(button(page, "Repeat hard")).isVisible();
        assertThat(button(page, "To deck")).isVisible();
    }

    // A fresh JDBC connection to the test container reads committed rows, not the browser session or a service cache.
    // The aggregate covers every date, so the daily upsert and a run across midnight are both accounted for.
    private static DeckStats readStats() throws SQLException {
        final String sql = """
                SELECT d.id AS deck_id, COALESCE(SUM(s.viewed), 0) AS viewed,
                       COALESCE(SUM(s.correct), 0) AS correct, COALESCE(SUM(s.hard), 0) AS hard
                FROM decks d
                JOIN users u ON u.id = d.user_id
                LEFT JOIN deck_daily_stats s ON s.deck_id = d.id
                WHERE u.email = ? AND d.title = ?
                GROUP BY d.id
                """;
        final CustomPostgreSQLContainer container = CustomPostgreSQLContainer.getInstance();
        try (var connection = DriverManager.getConnection(
                        container.getJdbcUrl(), container.getUsername(), container.getPassword());
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, DEMO_USER);
            statement.setString(2, DECK_TITLE);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    fail("the demo learner owns the deck");
                }
                final DeckStats result = new DeckStats(
                        rows.getLong("deck_id"),
                        new Counts(rows.getLong("viewed"), rows.getLong("correct"), rows.getLong("hard")));
                if (rows.next()) {
                    fail("the demo learner owns exactly one matching deck");
                }
                return result;
            }
        }
    }

    private record DeckStats(long deckId, Counts counts) {}

    private record Counts(long viewed, long correct, long hard) {
        private Counts minus(final Counts before) {
            return new Counts(viewed - before.viewed, correct - before.correct, hard - before.hard);
        }
    }

    private static Locator button(final Page page, final String name) {
        return page.getByRole(
                AriaRole.BUTTON, new Page.GetByRoleOptions().setName(name).setExact(true));
    }
}
