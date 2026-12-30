# Contributing to Memocards

Memocards is an open-source educational project under the [MIT License](../LICENSE). By contributing, you agree that
your contributions are licensed under the same terms. Be respectful, patient and open to feedback.

## Setup

You need JDK 21, Docker with Docker Compose, Git, make, curl, lsof, and Node.js (version in `.nvmrc`) for the frontend and the scripts.
After `npm ci`, `npm run check` can run offline in a Node-equipped cloud container: ESLint, Prettier, cspell,
dependency-cruiser, knip, jscpd, CSS/YAML checks, types, standards and script unit tests.
It does not build or test the Java application. The full verification environment also needs
[gitleaks](https://github.com/gitleaks/gitleaks) for the required staged secret scan, JDK 21 and Gradle dependencies,
Docker for PostgreSQL integration tests, and the pinned Chromium for browser tests.
Run the remaining checks in a fully equipped local or cloud environment; report any checks not run.

```bash
git clone https://github.com/apolenkov/memocards.git
cd memocards
git checkout -b feature/your-feature-name
cp .env.example .env    # the defaults work on a local machine
npm ci                # also installs the Git hooks from lefthook.yml
make dev              # start PostgreSQL, then the application with the dev profile
```

`make help` lists the other targets. Gradle tasks are called directly:

```bash
./gradlew spotlessApply      # format the Java code
./gradlew test               # unit tests and the coverage gate
./gradlew integrationTest    # integration tests, needs Docker
./gradlew installBrowser     # install the pinned headless Chromium once
./gradlew browserTest        # learner flow and persisted session, needs Docker
./gradlew codeQuality        # Checkstyle, PMD, SpotBugs, SonarLint
./gradlew check              # tests and static analysis
./gradlew mutationTest       # breaks the review schedule and access rules, checks that tests notice
npm run check                # TypeScript scripts, stylesheets and local YAML checks
```

With Chromium already installed, `./gradlew browserTest` took 20 to 40 seconds locally. The first run also downloads
Chromium if needed.

## Bugs and ideas

Open an [issue](https://github.com/apolenkov/memocards/issues); questions go there too. Look for a similar issue first.

- A bug: steps to reproduce, what you expected, what happened, and the versions of the OS, Java and Docker.
- A feature: the problem it solves, your solution and the alternatives.
- A vulnerability: follow [SECURITY.md](../SECURITY.md), not a public issue.

## Coding rules

TypeScript tools follow the [shared coding standard](../standards/README.md); run `npm run standards:verify`.

Spotless (Palantir Java Format), Checkstyle, PMD, SpotBugs and SonarLint check the Java style. The project adds:

1. **Layers.** `domain/` holds ports, use case interfaces and domain events and uses Spring only for `Pageable` and
   `ApplicationEvent` ([ADR-0003](adr/adr-0003-vaadin-25-and-jdbctemplate.md)). `service/` implements the
   use cases, `infrastructure/` the JDBC adapters, `views/` the Vaadin screens.
2. **Dependencies** come through the constructor, not through `@Autowired` fields.
3. **DTOs** are records.
4. **SQL** lives in text blocks of the `*SqlQueries` classes, with bound parameters.
5. **`@Transactional`** is used on services, not on repositories.
6. **UI text** goes through `getTranslation("key")`, with the key in the English, Spanish and Russian files.
7. **Javadoc** is required for public classes, methods and constants, except for obvious getters and for tests.
8. **Language.** The repository is in English: Russian is allowed only in the files named in `ALLOWED` of
   `scripts/checks/check-repo-language.test.ts`: translations, demo word data and samples. The test fails on
   Cyrillic anywhere else; add a new translation to that list with its reason.

```java
static final String FIND_BY_ID = """
    SELECT id, email, name
    FROM users
    WHERE id = ?
    """;
```

## Tests

- A unit test covers one class with Mockito. An integration test extends `BaseIntegrationTest`, ends with
  `IntegrationTest` and runs on PostgreSQL in Testcontainers.
- New service code comes with unit tests, a change to SQL with an integration test, a change to access rules or
  authentication with a test for the other user's case.
- `LearnerFlowBrowserTest` runs the learner flow against a real test instance and independently checks the saved result.
  For other pages, run `make demo` and click through what you changed.
- The unit-test coverage gates are defined in [build.gradle.kts](../build.gradle.kts).
  See [testing strategy](architecture/testing-strategy.md#coverage-gate) for the scope and measured coverage.

## Commits

Use [Conventional Commits](https://www.conventionalcommits.org/): `<type>(<scope>): <subject>`, with the types `feat`,
`fix`, `docs`, `style`, `refactor`, `test`, `build`, `ci` and `chore`. Say in the body why the change is needed.

```text
fix(auth): prevent password reset token reuse

Reset tokens can be used once and expire after 24 hours.

Fixes #58
```

## Pull requests

1. Rebase your branch on `origin/master`.
2. Before merge, run `make verify`: it runs `./gradlew check`, `./gradlew mutationTest`,
   `./gradlew integrationTest`, `./gradlew browserTest` and `npm run check`. The integration and browser tests need
   Docker. The browser task builds the Vaadin frontend and installs the pinned headless Chromium through
   `installBrowser` when needed. The first run with a Chromium download has not been timed.
3. Update the README for user-facing changes and add screenshots for UI changes.
4. Describe what changed and why, and link the issue.

Keep build output and generated Vaadin frontend files out of the pull request. If you edited Markdown and have
`slop-lint` on your PATH, run `make lint-docs DOC=path/to/file.md`; check the links and commands you changed.
