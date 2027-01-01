# Decisions recorded in this repository

This page lists decisions that the repository itself records: ADRs, the architecture pages, the README and
commit messages. Each row names the place where it is written, and the reason or the cost only where that place
states one. A row without a reason means that no place in the repository gives one.

The page adds no decision of its own and does not say who typed a given line. Several commits carry a
`Co-authored-by: Claude` trailer (for example `e4dfc81` and `0820c42`); the trailer is the only record of that.

## Architecture and design

| Decision | Recorded in | Reason or cost as written there |
|----------|-------------|---------------------------------|
| Vaadin Flow 25 on Spring Boot 4 for the UI, with server-side Java components | [ADR-0003](../adr/adr-0003-vaadin-25-and-jdbctemplate.md); commit `51599fd` (2026-11-24) | ADR-0001, now superseded: "Server-side UI with strong Java ergonomics desired." |
| `JdbcTemplate` with explicit SQL behind the ports in `domain/port`; no JPA | [ADR-0001](../adr/adr-0001-adopt-vaadin-and-spring-data-jdbc.md), [ADR-0003](../adr/adr-0003-vaadin-25-and-jdbctemplate.md) | Reason (ADR-0001): "Prefer explicit SQL control over JPA for performance predictability." Cost (ADR-0003): "Mapping and paging are written by hand, so new entities cost more code than with an ORM." |
| Flyway owns the schema | [ADR-0003](../adr/adr-0003-vaadin-25-and-jdbctemplate.md) | Not recorded |
| `Pageable` from `spring-data-commons` stays in the card port and use case | [ADR-0003](../adr/adr-0003-vaadin-25-and-jdbctemplate.md) | Reason: "our own paging type would add code without changing behaviour." Cost: the domain is "not fully free of Spring". |
| Historical (retired): nginx as the edge proxy (TLS, headers), Traefik as the internal router | [ADR-0002](../adr/adr-0002-nginx-plus-traefik-hybrid.md) | "Need stable SSL termination and security headers." and "Need dynamic discovery/routing for containers without Nginx reloads." |
| One application instance and one PostgreSQL instance; scale vertically first; no sticky sessions | [non-functional-requirements.md](non-functional-requirements.md) (Availability, Scalability); README, Known limitations | Vaadin keeps UI state in the server session, so a second instance needs sticky sessions. |
| Historical (retired): daily production backups | Earlier production operations | The local repository has no automatic backup service. |

## Security

For private vulnerability reporting, see [SECURITY.md](../../SECURITY.md).

| Decision | Recorded in | Reason or cost as written there |
|----------|-------------|---------------------------------|
| The password reset token reaches the user only through the `PasswordResetNotifier` port; the database keeps a SHA-256 hash; one neutral message for known and unknown addresses | commit `b41ad4a` (#15); [security.md](security.md) (Password reset) | Commit message: the earlier form let anyone who knew an email address take over that account. |
| No email channel; in `dev` and `make demo` the reset link is delivered to an owner-only local file, not the log | README, Known limitations; [security.md](security.md) (Known gaps) | Not recorded |
| An address with five failed sign-ins in 15 minutes is alerted and refused until the window ends; accounts are not locked | README, Known limitations; [security.md](security.md) (Known gaps); commit `1c3ea54` (#34) | Commit message: before the block "nothing stopped the address: it could keep guessing passwords." |
| The Content-Security-Policy allows inline scripts and `eval` | README, Known limitations; [security.md](security.md) (Known gaps) | "because Vaadin Flow needs them." |
| A password reset does not end the user's other sessions | README, Known limitations; [security.md](security.md) (Known gaps) | Not recorded |

## Build, tests and CI

| Decision | Recorded in | Reason or cost as written there |
|----------|-------------|---------------------------------|
| Every third-party GitHub Action is pinned to a commit SHA; values from a pull request go through `env`, not into the script text | commit `e4dfc81` (#2) | Commit message: a fork controls the branch name. |
| Dependabot runs on the 1st of each month; all version updates, Docker Compose images included, land in one grouped pull request per run, and security updates are grouped per ecosystem | commits `0820c42` (#5), `b41ad4a` (#15, adds the Docker Compose entry) and `e03195e` (earlier schedule); current [Dependabot configuration](../../.github/dependabot.yml) | Not recorded |
| MIT license | commits `faf7a6f` (#1) and `e4dfc81` (#2) | Not recorded |
| Unit tests have separate coverage gates for the business core and all main classes; untested classes count as zero | [build.gradle.kts](../../build.gradle.kts); [testing strategy](testing-strategy.md#coverage-gate) | "The floor is raised as coverage grows." |
| The learner flow has a browser test in the pre-merge verification; other UI flows are checked by hand on `make demo` | [testing-strategy.md](testing-strategy.md) (Layers) | Not recorded |

## Not recorded

Earlier architecture notes described a small deployment on one VM. Production operations are no longer supported. A search of `docs/architecture` finds no reason for running the whole monitoring stack (Prometheus, Loki, Promtail,
Grafana, Alertmanager, node-exporter, cAdvisor) on that VM, and none for the rows marked "Not recorded" above. Only the owner can give
them; an answer can be added to this page as a row with its source.
