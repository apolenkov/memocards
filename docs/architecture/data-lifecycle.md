# Data Lifecycle

## Schema Migrations
- Tooling: Flyway. Naming: `V{version}__{description}.sql`.
- Policy: One change per migration. Never modify applied migrations.

## Backups & Restore
- Backups: daily full `pg_dump` at 02:00 (Ansible role `backup`). `cleanup-backups.sh` keeps daily copies
  for 7 days and removes any backup older than `backup_retention_days` (30).
- Restore check: `verify-backup.sh` from the same role checks that a dump can be read.
- The dumps are files in `backup_path` (`/opt/memocards/backups`) on the host, outside Docker.
  `playbooks/cleanup-docker.yml` deletes the database volume and every other volume of the project, but not these files
  (see [Cleaning a server](release-and-environments.md#cleaning-a-server-cleanup-dockeryml)).
- Recovery point: up to 24 hours, because backups are daily.

### Restore Steps (compose)
1. Stop app access (maintenance)
2. Create fresh Postgres container with restore volume
3. Restore dump into target DB
4. Point app to restored DB or swap volumes
5. Verify smoke tests; reopen traffic

## Data Evolution
- Backward-compatible migrations preferred; index management tracked.
- Large changes: plan with maintenance window.

## Links
- Flyway SQL: [db/migration](../../src/main/resources/db/migration/)
- JDBC adapters: [`*JdbcAdapter`](../../src/main/java/org/apolenkov/application/infrastructure/repository/jdbc/adapter/)
