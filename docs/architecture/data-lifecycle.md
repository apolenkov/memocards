# Data Lifecycle

## Schema Migrations
- Tooling: Flyway. Naming: `V{version}__{description}.sql`.
- Policy: One change per migration. Never modify applied migrations.

## Local data and backups

The local PostgreSQL database uses the named data volume in `docker-compose.yml`.
Stopping the demo or the app with `make demo-stop` or `make docker-stop` keeps that volume.

There is no automated backup or restore service in the local repository. Keep a separate verified
backup of any irreplaceable local data before destructive maintenance. `make erase` deliberately
removes local PostgreSQL data; it is not a normal stop command.

## Data Evolution
- Backward-compatible migrations preferred; index management tracked.
- Large changes: plan with maintenance window.

## Links
- Flyway SQL: [db/migration](../../src/main/resources/db/migration/)
- JDBC adapters: [`*JdbcAdapter`](../../src/main/java/org/apolenkov/application/infrastructure/repository/jdbc/adapter/)
