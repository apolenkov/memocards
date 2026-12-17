# Testing strategy

## Layers

| Layer           | What it checks                                                                                      | Tools                                               | Runs in                                   |
| --------------- | --------------------------------------------------------------------------------------------------- | --------------------------------------------------- | ----------------------------------------- |
| Unit            | Services, domain rules, caches, practice sessions, some view helpers                                | JUnit Jupiter, Mockito, AssertJ                     | `./gradlew test`, no Docker               |
| Integration     | SQL adapters, dynamic card filters, batch operations, cache wiring, deck ownership, actuator access | Spring Boot test context, Testcontainers PostgreSQL | `./gradlew integrationTest`, needs Docker |
| Static analysis | Formatting, style, bug patterns                                                                     | Spotless, Checkstyle, PMD, SpotBugs, SonarLint      | `./gradlew spotlessCheck codeQuality`     |

There are no browser (end-to-end) tests yet. UI flows are checked by hand on `make demo`.

## Rules

- `test` excludes `*IntegrationTest`; those run only in `integrationTest`, which CI runs in its own job.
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

## Manual end-to-end run on 2026-12-09

One run of `make demo` (jar `0.9.1-55-g51dd6f38`) walked the learner flow in a browser: headless
Chromium driven by `agent-browser`. The steps below come from its text snapshots; five screenshots of
the run are attached to the `task-1338-media` release. They show the start and summary of the five-card
session, the nothing-due answer, the summary that offers "Repeat hard", and the statistics.

- Sign-in as `user@example.com`; the four seeded decks appear, each at 0% progress.
- "English Basics" → "Practice due cards" listed the five new cards in id order. The progress line
  moved 0 → 20 → 40 → 60 → 80 → 100% as every card was answered know, and the summary reported
  "Correct: 5/5".
- The deck screen then said "All cards learned!"; the deck list showed 100% and "5 learned of 5".
- A second "Practice due cards" answered with `No cards in "English Basics" are due and no new
cards are left for today` and a way back, instead of an empty card.
- "IT - terms": the first card was answered hard, the summary offered "Repeat hard", and that button
  started a one-card session with the same card. The statistics page then showed 2 sessions,
  11 viewed, 10 correct and 1 hard over both decks.

![The due session starts with the first of five new cards](https://github.com/apolenkov/memocards/releases/download/task-1338-media/e2e-2026-12-09-due-session.jpg)
![The summary of the five-card session](https://github.com/apolenkov/memocards/releases/download/task-1338-media/e2e-2026-12-09-summary.jpg)
![The nothing-due answer of the second due session](https://github.com/apolenkov/memocards/releases/download/task-1338-media/e2e-2026-12-09-nothing-due.jpg)
![The summary that offers "Repeat hard"](https://github.com/apolenkov/memocards/releases/download/task-1338-media/e2e-2026-12-09-repeat-hard.jpg)
![Statistics after both sessions](https://github.com/apolenkov/memocards/releases/download/task-1338-media/e2e-2026-12-09-statistics.jpg)

Not covered by this run: a narrow screen, the other two languages, and the admin pages.

## Coverage gate

Two tasks fail the build on unit tests: `jacocoTestCoverageVerification` keeps line coverage of the
`domain`, `model` and `service` packages at 63% or higher, and `jacocoAllClassesCoverageVerification` keeps
line coverage of all main classes at 24% or higher, counting untested classes as zero. The floors
are raised as coverage grows; when they were set, the business-core coverage was about 65% (floor
63%) and the all-class coverage was about 24.7% (floor 24%).

## Test data

- Unit tests build their objects in the test class and mock the ports.
- Integration tests run in transactions that roll back, or create users with unique emails, so they do
  not depend on run order.
- `make demo` seeds demo users and decks (`SEED_DEMO_DATA=true`).
