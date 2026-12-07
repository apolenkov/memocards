# How this project is built

The numbers on this page come from `git log` on `master` at commit `ea2a88c` (2026-12-06).
Русская версия: [how-it-was-built.ru.md](how-it-was-built.ru.md).

## Who does what

The repository starts on 2025-08-12. It was the graduation project of the OTUS course
"Java Developer. Professional" (see [History and releases](../README.md#history-and-releases)). The 558 commits
up to the graduation release `v0.9.1` (2025-11-08) carry no `Co-Authored-By` trailer. The public version starts on
2026-11-18. Of the 21 commits on `master` since then, 11 carry a trailer that names a Claude model (Sonnet 5.5,
Opus 5.5 or Haiku 5.5). The trailer shows participation, not a share of the code, so this page gives no share, and a
commit without a trailer says nothing about the tools behind it. Dependabot opens version updates once a month
([`.github/dependabot.yml`](../.github/dependabot.yml)).

Since 2026-11-22 each change reaches `master` through a pull request: 18 of 18 commits at `ea2a88c`. The first
three commits of the public version, on 2026-11-18, went to `master` directly. The [review rules](../REVIEW.md) ask
for a review in a fresh context, separate from the author, and for a model-authored change to be reviewed by a model
from a different family, with at most three review passes per change.

## Decisions

Architecture decisions are recorded in [docs/architecture/adr/](architecture/adr/README.md):

- [ADR-0001](architecture/adr/ADR-0001-adopt-vaadin-and-spring-data-jdbc.md), first committed on 2025-10-30,
  chose Vaadin 24 and Spring Data JDBC with explicit SQL. ADR-0003 supersedes it.
- [ADR-0002](architecture/adr/ADR-0002-nginx-plus-traefik-hybrid.md), also first committed on 2025-10-30, put Nginx
  at the edge (SSL, headers) and Traefik behind it as the internal router.
- [ADR-0003](architecture/adr/ADR-0003-vaadin-25-and-jdbctemplate.md) was added on 2026-12-06 in
  [#15](https://github.com/apolenkov/memocards/pull/15). The code runs Vaadin 25 and calls `JdbcTemplate` with
  explicit SQL, and "the ADR has to describe what the code does".

## Before 2026

The first commit that adds `.cursor/rules` (`0c6cc19`, 2025-08-27) is titled "chore: add standardized coding and
communication rules". The set of `.mdc` rule files in that folder changed over time. Pull request
[#15](https://github.com/apolenkov/memocards/pull/15) removed the last ten of them (`b41ad4a`).

## What did not go well

The graduation release `v0.9.1` has several security flaws. A review found them in December 2026, and #15 fixed them; the two most serious:
the password reset page showed the reset token to whoever entered an email address, and a deck could be opened by
its id without a check that it belongs to the user. The README says not to deploy `v0.9.1`.
