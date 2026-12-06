# Testing strategy

## Layers

| Layer | What it checks | Tools | Runs in |
|-------|----------------|-------|---------|
| Unit | Services, domain rules, caches, practice sessions, some view helpers | JUnit Jupiter, Mockito, AssertJ | `./gradlew test`, no Docker |
| Integration | SQL adapters, dynamic card filters, batch operations, cache wiring, deck ownership, actuator access | Spring Boot test context, Testcontainers PostgreSQL | `./gradlew integrationTest`, needs Docker |
| Static analysis | Formatting, style, bug patterns | Spotless, Checkstyle, PMD, SpotBugs, SonarLint | `./gradlew spotlessCheck codeQuality` |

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

## Coverage gate

`jacocoTestCoverageVerification` fails the build when line coverage of the `domain`, `model` and
`service` packages drops below 63% on unit tests. Vaadin views are not gated. The floor is raised as
coverage grows; the measured value is 63.7% (1029 of 1615 lines, 411 unit tests), so the margin is under one point (about 11 lines).

## Test data

- Unit tests build their objects in the test class and mock the ports.
- Integration tests run in transactions that roll back, or create users with unique emails, so they do
  not depend on run order.
- `make demo` seeds demo users and decks (`SEED_DEMO_DATA=true`).
