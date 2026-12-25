# Data Lifecycle

## Schema Migrations
- Tooling: Flyway. Naming: `V{version}__{description}.sql`.
- Policy: One change per migration. Never modify applied migrations.

## Backups & Restore
- Backups: daily full `pg_dump` at 02:00 (Ansible role `backup`). `cleanup-backups.sh` keeps daily copies
  for 7 days and removes any backup older than `backup_retention_days` (30).
- Restore check: `verify-backup.sh` runs after each backup. It tests the gzip file and lists the archive with
  `pg_restore --list` inside the database container, which reads it from standard input. If either step fails, the
  script exits with code 1; `backup-db.sh` then logs the failure to `backup.log`, keeps the file for diagnosis and
  exits with code 1. Listing the archive does not prove that the dump restores.
  `scripts/checks/check-verify-backup.test.ts` covers the script with a fake docker.
- The dumps are files in `backup_path` (`/opt/memocards/backups`) on the host, outside Docker.
  `playbooks/cleanup-docker.yml` deletes the database volume and every other volume of the project, but not these files
  (see [Cleaning a server](release-and-environments.md#cleaning-a-server-cleanup-dockeryml)).
- Recovery point: up to 24 hours, because backups are daily.

### Restore Steps (compose)

A dump is a `pg_dump --format=custom` archive inside gzip (see `backup-db.sh`). Names below come from the Ansible
variables: database `memocards`, user `memocards_user`, dumps in `/opt/memocards/backups/{daily,weekly,monthly}/`.

1. Stop app access (maintenance): `docker stop memocards-app-prod`.
2. Create a fresh Postgres container with its own volume. Use the production image, `postgres:16-alpine`:

   ```bash
   docker run -d --name memocards-postgres-restore \
     -e POSTGRES_DB=memocards -e POSTGRES_USER=memocards_user \
     -e POSTGRES_PASSWORD='<database password>' \
     -v memocards_restore:/var/lib/postgresql/data postgres:16-alpine
   ```

3. Restore the dump into the target database. `pg_restore` reads the archive from standard input:

   ```bash
   gunzip -c /opt/memocards/backups/daily/<dump>.sql.gz | docker exec -i memocards-postgres-restore \
     pg_restore -U memocards_user -d memocards --no-owner --no-acl --exit-on-error
   ```

   The target database has to be empty. A restore over existing tables fails with "relation already exists".
   Add `--clean --if-exists` for that case.
4. Point app to restored DB or swap volumes.
5. Verify smoke tests; reopen traffic. Compare the row counts of a few tables with the source, for example
   `docker exec memocards-postgres-restore psql -U memocards_user -d memocards -c 'SELECT count(*) FROM <table>'`.

Step 3 was run on two throwaway `postgres:16-alpine` containers. The dump came from the command of `backup-db.sh`,
from a database with two tables (3 and 1000 rows). The restore into an empty database gave the same counts. A restore
over existing tables failed as described and passed with `--clean --if-exists`. The other steps were not run, and
nothing was run against a server.

## Data Evolution
- Backward-compatible migrations preferred; index management tracked.
- Large changes: plan with maintenance window.

## Links
- Flyway SQL: [db/migration](../../src/main/resources/db/migration/)
- JDBC adapters: [`*JdbcAdapter`](../../src/main/java/org/apolenkov/application/infrastructure/repository/jdbc/adapter/)
