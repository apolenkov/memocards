# Memocards

[Russian version](README.ru.md)

![Animated diagram, not a screen recording: four frames — words you learn stay in memory; a word card with a Show answer button; the translation, answered Know or Hard; words you know come back less often, after 1, 3 and 7 days](docs/gif/overview.gif)

A web app for learning words with flashcards: decks, cards, practice sessions, statistics,
a news admin page, and a UI in three languages (en, ru, es). Every answered card gets a due date,
so a "Practice due cards" session starts with what is due today. For people who want to learn words
and to run the tool themselves, not to sign up for a hosted service.

![Practice in Memocards: a study deck, a word, its translation and the session summary](https://github.com/apolenkov/memocards/releases/download/demo-media/demo.gif)

[![CI](https://github.com/apolenkov/memocards/actions/workflows/ci.yml/badge.svg)](https://github.com/apolenkov/memocards/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F)

Spaced repetition gives every answered card a due date: after "Know" it returns after 1, 3, 7, 14, 30, 60 and 120 days in turn, after "Hard" the same day.
On the deck screen the "Practice due cards" button next to "Practice" (an item of the actions menu on a narrow screen) starts a session of the cards that are due, followed by up to 10 new cards per deck per server day.

Compared with ready-made flashcard programs, Memocards is narrower: there is no public demo stand, no mobile app and
no offline mode, decks cannot be imported or exported, and the review intervals are the fixed steps above.

## Stack

- Java 21, Spring Boot 4.2, Spring Security, `JdbcTemplate` with explicit SQL
- Vaadin 25.3 (server-side UI)
- PostgreSQL 16, Flyway migrations
- Caffeine for the user cache; small session-scoped caches for decks, known cards and counts, invalidated through Spring application events
- JUnit 6, Mockito, Testcontainers; Checkstyle, SpotBugs, PMD, SonarLint, Spotless
- Local container image built with Jib; PostgreSQL and the app can run with Docker Compose.

## Architecture

Ports and adapters. Services depend on repository interfaces in `domain/port`; JDBC adapters implement
them. The domain is not fully framework-free: the card port uses Spring `Pageable` and domain events extend
`ApplicationEvent` ([ADR-0003](docs/adr/adr-0003-vaadin-25-and-jdbctemplate.md)).

```text
views/ (Vaadin UI)
   │
   ▼
service/ (use cases, @Transactional, access checks)
   │
   ▼
domain/port/ (repository interfaces)  ◄── domain/, model/ (entities, events)
   ▲
   │ implements
infrastructure/repository/jdbc/ (JDBC adapters, SQL)
   │
   ▼
PostgreSQL (schema in db/migration, Flyway)
```

Where to start reading:

- [DeckAccessGuard](src/main/java/org/apolenkov/application/service/security/DeckAccessGuard.java): who may see
  and change a deck; [DeckOwnershipIntegrationTest](src/test/java/org/apolenkov/application/service/security/DeckOwnershipIntegrationTest.java) proves it on PostgreSQL.
- [CardQueryBuilder](src/main/java/org/apolenkov/application/infrastructure/repository/jdbc/sql/CardQueryBuilder.java):
  search and filters built from fixed SQL fragments with bound parameters.
- [PasswordResetService](src/main/java/org/apolenkov/application/service/security/PasswordResetService.java):
  hashed one-time tokens, a notifier port, a cooldown between requests.
- [PracticeSessionService](src/main/java/org/apolenkov/application/service/practice/PracticeSessionService.java):
  the practice flow, kept out of the Vaadin views.

Documents:

- [architecture.md](docs/architecture/architecture.md): C4 diagrams (context, containers, components),
  database schema, authentication and cache invalidation flows, local runtime
- [ADR](docs/adr/README.md): architecture decisions
- [how-it-was-built.md](docs/how-it-was-built.md): pull requests, review rules, agent participation, decisions
- [author-decisions.md](docs/architecture/author-decisions.md): decisions that the repository records, each with its source
- [security.md](docs/architecture/security.md),
  [testing-strategy.md](docs/architecture/testing-strategy.md),
  [observability.md](docs/architecture/observability.md),
  [ci-cd.md](docs/architecture/ci-cd.md),
  [non-functional-requirements.md](docs/architecture/non-functional-requirements.md)
- [CONTRIBUTING.md](docs/CONTRIBUTING.md): how development works
- [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md): community standards and conduct
- [CHANGELOG.md](CHANGELOG.md): release history
- [SECURITY.md](SECURITY.md): private vulnerability reporting

## Getting started: run locally

The repository supports local use only; server deployment is no longer maintained. You need JDK 21 (Temurin or `brew install openjdk@21`) and Docker with Docker Compose.
Install Git, make, curl, lsof and Node.js (the version in `.nvmrc`, with npm). The checks are npm commands from
`package.json`; the local demo and check scripts run with `node`.

### Demo in one command

```bash
git clone https://github.com/apolenkov/memocards.git
cd memocards
make demo         # PostgreSQL in Docker and the app with demo data on http://localhost:8080
make demo-stop    # stop the containers; the data volume stays
```

`make demo` creates `.env` from `.env.example` if it is missing, starts the database, builds the jar
with the production frontend bundle and prints the URL and demo logins when the app is ready.
On a fresh database, the English Basics deck teaches English words with Spanish translations. Travel and IT use Russian translations.
The first run takes a few minutes while Gradle downloads dependencies and builds the frontend. Both local Java launch
commands bind to 127.0.0.1; database readiness has a 90-second deadline.
If port 8080 is busy, run `SERVER_PORT=8081 make demo` instead.
Stop the app with Ctrl+C.

### Development

```bash
git clone https://github.com/apolenkov/memocards.git
cd memocards
cp .env.example .env      # the defaults work on a local machine

make dev                # start PostgreSQL, then ./gradlew bootRun with the dev profile
```

The app opens on http://localhost:8080. With `SEED_DEMO_DATA=true` (as in `.env.example`) it creates two
users: `user@example.com` / `user` and `admin@example.com` / `admin`.

App and database in containers (`docker-compose.yml` + `docker-compose.dev.yml`):

```bash
make jib                # build the image locally with Jib
make docker             # start app + postgres, app on 127.0.0.1:8080
make docker-stop
```

Build the app image with `make jib` first: Compose never pulls a missing app image from a registry.

## Tests and checks

```bash
./gradlew test              # unit tests and the coverage gate
./gradlew integrationTest   # integration tests, needs Docker (Testcontainers)
./gradlew installBrowser    # install the pinned headless Chromium once
./gradlew browserTest       # learner flow and persisted session, needs Docker
./gradlew check             # unit tests and static analysis
make verify                 # checks before merge; also needs Docker and the npm dependencies
```

The full local check list is in [Pull requests](docs/CONTRIBUTING.md#pull-requests).

## Known limitations

- There is no email channel. In `make dev` and `make demo` the password reset link is delivered to a local
  temporary file with owner-only permissions (0600). The log gives only its path (`logs/demo-console.log` for
  the demo). Read the file as the application user, open the relative
  link on the running app, and delete the file after use. Other profiles do not deliver reset links.
- After five failed logins within 15 minutes from one address (an IPv4 address or an IPv6 /64) the application logs an
  alert and refuses further logins from it, even with a correct password, until the 15 minutes end. The count is kept
  in memory, so a restart clears it.
- Test coverage is uneven: the unit-test gates cover the business core and all main classes, counting untested
  classes as zero. See the current thresholds in [build.gradle.kts](build.gradle.kts) and measured coverage in
  the [testing strategy](docs/architecture/testing-strategy.md#coverage-gate).
  Server-side Vaadin tests cover deck and card actions, practice progress and navigation.
  One browser scenario covers sign-in, a due-card session and its persisted result;
  other UI flows still need manual checks.
- The Content-Security-Policy allows inline scripts and `eval`, because Vaadin Flow needs them.
- Demo users are created only when `SEED_DEMO_DATA=true` (off by default, on in `.env.example`). Local passwords
  are `admin` and `user`. Do not expose the local demo to other networks.
- Resetting a password does not end the user's other sessions.
- The practice defaults (cards per session, order, direction) are kept in the browser session and return to
  the defaults after sign-out.
- One application instance. Vaadin keeps UI state in the server session, so scaling out needs sticky
  sessions, which are not configured.

## History and releases

Graduation project of the OTUS course "Java Developer. Professional", 2025. The
[graduation release v0.9.1](https://github.com/apolenkov/memocards/tree/v0.9.1) used Spring Boot 3.5.5 and
Vaadin 24.9.2; `master` runs on the stack above. The [releases](https://github.com/apolenkov/memocards/releases) go
from `v0.1.0` to `v0.10.0`. The build version comes from `git describe`. How the project is made and who takes
part: [how it was built](docs/how-it-was-built.md).

The graduation release has several security flaws. A review found them in December 2026; they are fixed in
[#15](https://github.com/apolenkov/memocards/pull/15). The two most serious: the password reset page showed the reset token to
whoever entered an email address, so any account could be taken over. A deck could be opened by its id
without a check that it belongs to the user. Do not use `v0.9.1`.

## Contributing and security

See [CONTRIBUTING.md](docs/CONTRIBUTING.md) for development and local checks. Report security issues privately as described in [SECURITY.md](SECURITY.md).

## License

MIT, see [LICENSE](LICENSE).
