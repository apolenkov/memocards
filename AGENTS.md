# Memocards

A web app for learning words with flashcards: Java 21, Spring Boot, Vaadin, PostgreSQL. A public repository.
Overview and local run: [README.md](README.md). Rules for code, tests, commits and pull requests:
[CONTRIBUTING.md](docs/CONTRIBUTING.md). Review: [REVIEW.md](REVIEW.md).

## Layout

```text
src/main/java/org/apolenkov/application/
  views/           Vaadin screens
  practice/        the practice feature: session rules, services, screens
  service/         use cases, transactions, access checks
  domain/, model/  ports, use cases, events, entities
  infrastructure/  JDBC adapters, SQL
src/main/resources/db/migration/  Flyway migrations
src/test/                         unit and integration tests
scripts/           TypeScript checks and deploy tools
infrastructure/    Ansible, server settings
docs/architecture/ architecture
docs/adr/          ADRs
standards/         copy of the shared code standard, verified by checksum
```

## Checks

```bash
make verify                # everything below; infrastructure/ and scripts/ also need npm run check:image-tag
./gradlew check            # unit tests and static analysis; does not build the Vaadin frontend
./gradlew verifyJibFrontend  # builds the production frontend and checks that the application JAR holds it
./gradlew mutationTest     # do the tests notice broken schedule and access rules
./gradlew integrationTest  # needs Docker
./gradlew browserTest      # the learner flow in headless Chromium; needs Docker
npm run check              # TypeScript scripts, stylesheets, deploy playbooks; needs Ansible and age
```

Which of them and which delivery checks a change needs before merge:
[Pull requests](docs/CONTRIBUTING.md#pull-requests).

## Never

- Put secrets, server addresses or personal data into files, logs or output; do not decrypt `*.age` files.
- Bypass the Git hooks (`--no-verify`).
- Edit `standards/`, or modify an applied migration.
- Run `deploy.yml` or another playbook against a server without being asked.
