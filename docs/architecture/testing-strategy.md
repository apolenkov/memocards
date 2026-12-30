# Testing strategy

## Layers

| Layer           | What it checks                                                                                      | Tools                                               | Runs in                                   |
| --------------- | --------------------------------------------------------------------------------------------------- | --------------------------------------------------- | ----------------------------------------- |
| Unit            | Services, domain rules, caches, practice sessions, some view helpers                                | JUnit Jupiter, Mockito, AssertJ                     | `./gradlew test`, no Docker               |
| Integration     | SQL adapters, dynamic card filters, batch operations, cache wiring, deck ownership, actuator access | Spring Boot test context, Testcontainers PostgreSQL | `./gradlew integrationTest`, needs Docker |
| Browser         | Sign-in, a due-card session, its summary and the persisted statistics                               | Playwright, headless Chromium, Testcontainers       | `./gradlew browserTest`, needs Docker     |
| Mutation        | Whether the unit tests notice a broken review schedule, access rule or password reset               | PITest, floor 85%                                   | `./gradlew mutationTest`, no Docker       |
| Static analysis | Formatting, style, bug patterns                                                                     | Spotless, Checkstyle, PMD, SpotBugs, SonarLint      | `./gradlew spotlessCheck codeQuality`     |

`LearnerFlowBrowserTest` covers one flow in real headless Chromium, with the production Vaadin frontend and isolated
PostgreSQL Testcontainers. It compares the summary with statistics read through a new JDBC connection after the
session. Other UI flows still need manual checks on `make demo`.

`./gradlew installBrowser` installs the pinned Playwright headless Chromium once; `./gradlew browserTest` runs it as
a separate task, with Docker. The browser task also depends on installation and frontend build. No external application
instance is used.

## Rules

- Report vulnerabilities found during testing privately, following [SECURITY.md](../../SECURITY.md).
- `test` excludes `*IntegrationTest` and `*BrowserTest`. Integration tests run in `integrationTest` (its own CI job);
  browser tests run separately with `browserTest`.
- Integration tests extend `BaseIntegrationTest`: one PostgreSQL container per run, Flyway migrations applied.
- Access rules are tested for the other user's case, not only the owner's
  (`DeckOwnershipIntegrationTest`, `CardUseCaseServiceTest`, `DeckUseCaseServiceTest`).
- Actuator access, health details by role, and the CSP and `nosniff` headers are tested through the Spring
  Security filter chain with MockMvc (`ActuatorSecurityIntegrationTest`). Headers on locally served Vaadin pages can also be checked by hand with `curl`.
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

Two tasks fail the build on unit tests: `jacocoTestCoverageVerification` gates the `domain`, `model` and
`service` packages, and `jacocoAllClassesCoverageVerification` gates all main classes, counting untested classes
as zero. The active line, branch and method floors are defined in [build.gradle.kts](../../build.gradle.kts).
The branch floor for all main classes is 0.54 (54%).

The last unit test run covered 70.77% of lines, 55.33% of branches and 73.25% of methods across all main classes.
Coverage of the business core reached 77.91% of lines, 73.84% of branches and 83.99% of methods.
Raise the floors after measuring the new coverage.

## Test data

- Unit tests build their objects in the test class and mock the ports.
- Integration tests run in transactions that roll back, or create users with unique emails, so they do
  not depend on run order.
- `make demo` seeds demo users and decks (`SEED_DEMO_DATA=true`).
