# Memocards

A web app for learning words with flashcards: Java 21, Spring Boot, Vaadin, PostgreSQL. A public repository.
Overview and local run: [README.md](README.md). Rules for code, tests, commits and pull requests:
[CONTRIBUTING.md](docs/CONTRIBUTING.md). Review: [REVIEW.md](REVIEW.md).

## Layout

```text
src/main/java/org/apolenkov/application/
  views/           Vaadin screens
  service/         use cases, transactions, access checks
  domain/, model/  ports, use cases, events, entities
  infrastructure/  JDBC adapters, SQL
src/main/resources/db/migration/  Flyway migrations
src/test/                         unit and integration tests
scripts/           TypeScript checks and local launch tools
infrastructure/    legacy ignore protections only
docs/architecture/ architecture
docs/adr/          ADRs
standards/         copy of the shared code standard, verified by checksum
```

## Checks

```bash
make verify                # all local Java, frontend, YAML and script checks
./gradlew check            # unit tests and static analysis
./gradlew mutationTest     # do the tests notice broken schedule and access rules
./gradlew integrationTest  # needs Docker
npm run check              # local TypeScript scripts, stylesheets and YAML checks
```

Which local checks a change needs before merge:
[Pull requests](docs/CONTRIBUTING.md#pull-requests).

## Never

- Put secrets, server addresses or personal data into files, logs or output; do not decrypt `*.age` files.
- Bypass the Git hooks (`--no-verify`).
- Edit `standards/`, or modify an applied migration.
- Publish images to a registry or operate external servers; this repository supports local use only.
