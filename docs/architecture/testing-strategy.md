# Testing strategy

## Layers

| Layer           | What it checks                                                                                      | Tools                                               | Runs in                                   |
| --------------- | --------------------------------------------------------------------------------------------------- | --------------------------------------------------- | ----------------------------------------- |
| Unit            | Services, domain rules, caches, practice sessions, some view helpers                                | JUnit Jupiter, Mockito, AssertJ                     | `./gradlew test`, no Docker               |
| Integration     | SQL adapters, dynamic card filters, batch operations, cache wiring, deck ownership, actuator access | Spring Boot test context, Testcontainers PostgreSQL | `./gradlew integrationTest`, needs Docker |
| Mutation        | Whether the unit tests notice a broken review schedule, access rule or password reset               | PITest, floor 85%                                   | `./gradlew mutationTest`, no Docker       |
| Browser         | Sign-in, one practice session and its summary with the production frontend, on the demo data        | Playwright, headless Chromium, Testcontainers       | `./gradlew browserTest`, needs Docker     |
| Static analysis | Formatting, style, bug patterns                                                                     | Spotless, Checkstyle, PMD, SpotBugs, SonarLint      | `./gradlew spotlessCheck codeQuality`     |

The browser test (`LearnerFlowBrowserTest`) covers one flow; the other pages are checked by hand on `make demo`.
`browserTest` first runs `installBrowser`, which downloads the headless Chromium of the pinned Playwright version to the
Playwright cache once. The application, its database and the browser run on this computer; no external service is used.

## Rules

- `test` excludes `*IntegrationTest` and `*BrowserTest`; they run only in `integrationTest` and `browserTest`, each in
  its own CI job.
- Integration tests extend `BaseIntegrationTest`: one PostgreSQL container per run, Flyway migrations applied.
- Access rules are tested for the other user's case, not only the owner's
  (`DeckOwnershipIntegrationTest`, `CardUseCaseServiceTest`, `DeckUseCaseServiceTest`).
- Actuator access, health details by role, and the CSP and `nosniff` headers are tested through the Spring
  Security filter chain with MockMvc (`ActuatorSecurityIntegrationTest`). Headers on Vaadin pages and behind
  nginx and Traefik were checked by hand with `curl`.
- Which password reset notifier runs in which profile is tested with `ApplicationContextRunner`
  (`PasswordResetNotifierProfilesTest`).
- Failed sign-ins are counted once each, from `POST /login` and from the login page
  (`FailedLoginMonitorIntegrationTest`); the counting window is unit-tested in `FailedAttemptTrackerTest`.

## Manual check of the learner flow

Run `make demo` and walk through these steps in a browser:

1. Sign in as `user@example.com`. The four seeded decks appear, each at 0% progress.
2. Open "English Basics" and press "Practice due cards". The session lists the five new cards; the progress grows by 20%
   with every card. Answer all of them with "Know": the summary says "Correct: 5/5".
3. The deck screen says "All cards learned!", and the deck list shows 100%.
4. Press "Practice due cards" again. The page says that no cards are due and offers a way back.
5. Open "IT - terms" and start practice. Answer the first card "Hard", then answer all remaining cards "Know".
   The summary offers "Repeat hard", which starts a session with that card.
6. The statistics page counts the sessions and the answers of both decks.

Repeat the changed pages on a narrow screen and in the other two languages, and open the admin news page as
`admin@example.com`.

## Coverage gate

Two tasks fail the build on unit tests: `jacocoTestCoverageVerification` keeps line, branch and method coverage
of the `domain`, `model`, `practice` and `service` packages at 83%, 74% and 87% or higher, and
`jacocoAllClassesCoverageVerification` keeps line, branch and method coverage of all main classes at 73%, 56%
and 74% or higher, counting untested classes as zero. The floors are raised as coverage grows; when they
were set, the business-core coverage was about 83.1% lines, 74.5% branches and 87.5% methods (floors 83%, 74%
and 87%), and the all-class coverage was about 73.2% lines, 57% branches and 74.6% methods (floors 73%, 56%
and 74%).

## Test data

- Unit tests build their objects in the test class and mock the ports.
- Integration tests run in transactions that roll back, or create users with unique emails, so they do
  not depend on run order.
- `make demo` seeds demo users and decks (`SEED_DEMO_DATA=true`).
