package org.apolenkov.application.browser;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;
import java.util.regex.Pattern;
import org.apolenkov.application.BaseIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Walks the learner flow in a real browser: sign-in, one practice session and its summary.
 * The application runs with the production frontend on the demo data that {@code make demo} shows.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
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
    @DisplayName("A learner signs in, answers every card of a deck and sees the summary")
    void learnerSignsInPracticesAndSeesSummary() {
        try (Playwright playwright = Playwright.create();
                Browser browser = playwright.chromium().launch();
                BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                        .setBaseURL("http://localhost:" + port)
                        .setLocale("en-US"));
                Page page = context.newPage()) {
            signIn(page);
            startDueSession(page);
            answerEveryCard(page);
            checkSummary(page);
        }
    }

    private static void signIn(final Page page) {
        page.navigate("/login");
        page.getByLabel("Email", new Page.GetByLabelOptions().setExact(true)).fill(DEMO_USER);
        page.getByLabel("Password", new Page.GetByLabelOptions().setExact(true)).fill(DEMO_PASSWORD);
        button(page, "Log in").click();
        assertThat(page).not().hasURL(Pattern.compile("/login"));
    }

    private static void startDueSession(final Page page) {
        page.navigate("/decks");
        page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName(DECK_TITLE))
                .click();
        button(page, "Practice due cards").click();
        assertThat(page).hasURL(Pattern.compile("/practice/\\d+\\?mode=due$"));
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

    private static Locator button(final Page page, final String name) {
        return page.getByRole(
                AriaRole.BUTTON, new Page.GetByRoleOptions().setName(name).setExact(true));
    }
}
