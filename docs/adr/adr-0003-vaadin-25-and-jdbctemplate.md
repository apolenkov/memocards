# ADR-0003: Vaadin 25 and JdbcTemplate with explicit SQL

## Status

Accepted. Supersedes [ADR-0001](./adr-0001-adopt-vaadin-and-spring-data-jdbc.md).

## Context

ADR-0001 chose Vaadin 24 and Spring Data JDBC. The code moved on:

- The UI runs on Vaadin 25 (`vaadinVersion` in `gradle.properties`) with Spring Boot 4.
- Data access does not use Spring Data JDBC repositories. Adapters in
  `infrastructure/repository/jdbc/adapter` call `JdbcTemplate` with SQL kept in
  `infrastructure/repository/jdbc/sql` and map rows by hand.

The ADR has to describe what the code does, so a reader does not look for repositories that do not exist.

## Decision

- Vaadin Flow 25 for the UI: server-side Java components, push, i18n, Lumo theme.
- `JdbcTemplate` with explicit SQL and bound parameters for all data access, behind the domain ports in
  `domain/port`. Batch writes use `JdbcTemplate.batchUpdate`.
- Flyway owns the schema.
- One place uses `JdbcTemplate` without a port: `config/init/ApplicationInitializer` runs `SELECT 1`
  at startup to check the connection. Generated load-test data (`dev` and `test` profiles only) goes through
  the `domain/port/SeedDataRepository` port.
- `spring-data-commons` stays only for `Pageable` in the card port and use case. This ties them to a
  Spring type; we accept it because our own paging type would add code without changing behaviour.

## Consequences

- Every query is visible and reviewable in one place; query plans are predictable.
- Mapping and paging are written by hand, so new entities cost more code than with an ORM.
- The domain is not fully free of Spring: ports use `Pageable`, and domain events extend
  `ApplicationEvent`. Moving off Spring would need those two replaced.

## Vaadin 25.3.10 compatibility

Stay on 25.3.10 until the test fixture provides a service event bus. With 25.4.0,
all six cases in `DeckViewActionsTest` fail when `DataFetchObserver` calls
`VaadinServiceEventBus.hasListener` because `eventBus` is null. The frontend generator
also adds three direct dependencies. Remove the Dependabot hold after reviewing
those packages and passing all six cases, the production frontend build and
`browserTest` on the new platform.

## PMD 7.29.0 compatibility

Keep PMD at 7.29.0. With 7.30.0, `pmdTest` reports 29 violations of
`ControlFlowInTest`. Refactor the affected tests before upgrading PMD and
rerun `pmdTest` and the complete Gradle `check` with the existing rules before
removing the Dependabot hold.

## Frontend Babel versions

Top-level `devDependencies` select Babel 8. The `vaadin.devDependencies` map
records Flow-generated versions (7.29.17); npm does not install it as a second
set of root dependencies. The lockfile contains one `@babel/core` (8.1.3),
required by the Babel 8 React preset and JSX plugins. Preact's signals transform
still requires Babel 7 helper packages (`^7.27.1`), so the lock keeps their 7.x
subtree. These are not duplicate core installations.

Keep the generated map unchanged; regenerate it with a compatible Vaadin release.
Remove an explicit Babel pin only when npm resolves the frontend without it and
the clean Gradle check, frontend build and browser test pass.
