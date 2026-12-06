# ADR-0003: Vaadin 25 and JdbcTemplate with explicit SQL

## Status

Accepted. Supersedes [ADR-0001](./ADR-0001-adopt-vaadin-and-spring-data-jdbc.md).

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
- Two places use `JdbcTemplate` without a port: `service/seed/generator/DataSeedRepository` writes generated
  load-test data (`dev` and `test` profiles only), and `config/init/ApplicationInitializer` runs `SELECT 1`
  at startup to check the connection.
- `spring-data-commons` stays only for `Pageable` in the card port and use case. This ties them to a
  Spring type; we accept it because our own paging type would add code without changing behaviour.

## Consequences

- Every query is visible and reviewable in one place; query plans are predictable.
- Mapping and paging are written by hand, so new entities cost more code than with an ORM.
- The domain is not fully free of Spring: ports use `Pageable`, and domain events extend
  `ApplicationEvent`. Moving off Spring would need those two replaced.
