# How this project is built

Russian version: [how-it-was-built.ru.md](how-it-was-built.ru.md).

## Who does what

The repository starts on 2025-08-12 as the graduation project of the OTUS course
"Java Developer. Professional" (see [History and releases](../README.md#history-and-releases)). The public version
starts on 2026-11-18.

Commits up to the graduation release `v0.9.1` (2025-11-08) carry no `Co-Authored-By` trailer. Many commits of the
public version carry one that names a Claude model. The trailer shows participation, not a share of the code, so this
page gives no share, and a commit without a trailer says nothing about the tools behind it. To list the commits with
the trailer, run `git log -i --grep='co-authored-by: claude'`.

Most changes reach `master` through pull requests, merged from the author's account. The [review rules](../REVIEW.md) ask for
a review in a fresh context, separate from the author, and for a model-authored change to be reviewed by a model from a
different family, with at most three review rounds. Dependabot opens version updates on the 1st of each month
([`.github/dependabot.yml`](../.github/dependabot.yml)).

## Decisions

Architecture decisions are recorded in [docs/adr/](adr/README.md):

- [ADR-0001](adr/adr-0001-adopt-vaadin-and-spring-data-jdbc.md) chose Vaadin 24 and Spring Data JDBC with
  explicit SQL. ADR-0003 supersedes it.
- [ADR-0002](adr/adr-0002-nginx-plus-traefik-hybrid.md) put Nginx at the edge (SSL, headers) and Traefik
  behind it as the internal router. That was the earlier deployment architecture; the supported
  [local runtime](architecture/release-and-environments.md#environments) uses direct loopback HTTP without a bundled reverse proxy.
- [ADR-0003](adr/adr-0003-vaadin-25-and-jdbctemplate.md) describes what the code does: Vaadin 25 and
  `JdbcTemplate` with explicit SQL.

Smaller decisions, each with its source: [author-decisions.md](architecture/author-decisions.md).

## What did not go well

The graduation release `v0.9.1` has several security flaws. A review found them in December 2026, and
[#15](https://github.com/apolenkov/memocards/pull/15) fixed them. The two most serious: the password reset page showed
the reset token to whoever entered an email address, and a deck could be opened by its id without a check that it
belongs to the user. Do not deploy `v0.9.1`.

Report newly discovered vulnerabilities privately as described in [SECURITY.md](../SECURITY.md).

## Verification checklist

- `npm test` — unit tests for the repository scripts.
- `npm run lint` and `npm run typecheck` — ESLint and TypeScript checks.
- `./gradlew build` — builds the application (there is no `npm run build` script).
- `make verify` — the full local gate, including `npm run check` and Gradle unit, mutation, integration and browser tests.

Run the required checks locally before merging a pull request; report the commands, outcomes and anything not run.
See [CONTRIBUTING.md](CONTRIBUTING.md) for prerequisites and the complete procedure.
See [CHANGELOG.md](../CHANGELOG.md) for release history.
