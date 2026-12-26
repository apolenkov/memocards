# Contributing to Memocards

Memocards is an open-source educational project under the [MIT License](../LICENSE). By contributing, you agree that
your contributions are licensed under the same terms. Be respectful, patient and open to feedback.

## Setup

You need JDK 21, Docker with Docker Compose, Git, make, curl, lsof, and Node.js (version in `.nvmrc`) for the frontend and the scripts.
`npm run check` runs the deploy playbooks against a fake docker, so it also needs `python3` with PyYAML and Ansible:
`ansible-core` on your PATH, or `uvx` or `pipx` to download it. The check of the age-encrypted deploy path also needs
`age` and `age-keygen`.
The pre-commit hook scans staged changes for secrets with [gitleaks](https://github.com/gitleaks/gitleaks); install it too.

```bash
git clone https://github.com/apolenkov/memocards.git
cd memocards
git checkout -b feature/your-feature-name
cp .env.example .env    # the defaults work on a local machine
npm ci                # also installs the Git hooks from lefthook.yml
make start            # PostgreSQL in Docker on 127.0.0.1:5432
make dev              # the application with the dev profile
```

`make help` lists the other targets. Gradle tasks are called directly:

```bash
./gradlew spotlessApply      # format the Java code
./gradlew test               # unit tests and the coverage gate
./gradlew integrationTest    # integration tests, needs Docker
./gradlew browserTest        # sign-in, a practice session and its summary in headless Chromium, needs Docker
./gradlew codeQuality        # Checkstyle, PMD, SpotBugs, SonarLint
./gradlew check              # tests and static analysis, without the Vaadin frontend
./gradlew verifyJibFrontend  # builds the production frontend, checks that the application JAR holds it
./gradlew mutationTest       # breaks the review schedule and access rules, checks that tests notice
npm run check                # TypeScript scripts, stylesheets and the deploy playbooks; needs Ansible and age
```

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
   `practice/` holds the whole practice feature: the session rules, its services and its screens.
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
- One browser test walks the learner flow (`LearnerFlowBrowserTest`); for any other page run `make demo` and click
  through what you changed.
- The build fails when coverage of `domain`, `model`, `practice` and `service` drops below 83% of lines, 74% of
  branches or 87% of methods, or of all main classes below 73% of lines, 56% of branches or 74% of methods.
  Details: [testing-strategy.md](architecture/testing-strategy.md).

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
2. Before merge, run `make verify`: it runs `./gradlew check`, `./gradlew verifyJibFrontend`,
   `./gradlew mutationTest`, `./gradlew integrationTest` and `./gradlew browserTest` (the last two need Docker), and
   `npm run check` (needs Ansible and age).
3. Before merge, if you changed `infrastructure/` or `scripts/`, run `npm run check:image-tag` (needs Docker
   Compose and Ansible; not part of `npm run check`).
4. Update the README for user-facing changes and add screenshots for UI changes.
5. Describe what changed and why, and link the issue.

Keep build output and generated Vaadin frontend files out of the pull request. If you edited Markdown and have
`slop-lint` on your PATH, run `make lint-docs DOC=path/to/file.md`; check the links and commands you changed.
