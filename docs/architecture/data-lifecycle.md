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

These commands are for a maintenance window on the deployment host, not the local demo. Block incoming traffic
and stop automatic deployments and backups until verification is complete. Keep the original database volume.

1. Change to the deployment directory (the one with production `.env` and the Compose files). In a Bash shell,
   define the same production Compose command that the deployment uses:

   ```bash
   memo_compose() {
     docker compose -p memocards-prod -f docker-compose.yml -f docker-compose.infrastructure.yml \
       -f docker-compose.prod.yml --profile prod "$@"
   }
   current_app_image=$(docker inspect --format '{{.Image}}' memocards-app-prod)
   memo_compose stop app
   docker inspect --format '{{range .Mounts}}{{if eq .Destination "/var/lib/postgresql/data"}}{{.Name}}{{end}}{{end}}' \
     memocards-postgres-prod
   ```

   Record the original volume name. Keep PostgreSQL available for read-only comparison, but do not write to it.

2. Create a separate volume and a container without network access. Set the database and user to the production
   values. In this example the names are the defaults. Enter the existing database password at the hidden prompt;
   it is not placed on the command line or in shell history.

   ```bash
   restore_volume="memocards_restore_$(date -u +%Y%m%d_%H%M%S)"
   if docker volume inspect "$restore_volume" >/dev/null 2>&1 ||
      docker container inspect memocards-postgres-restore >/dev/null 2>&1; then
     echo "Restore volume or container already exists; choose a new restore before continuing." >&2
     exit 1
   fi
   docker volume create "$restore_volume"
   read -rsp "Existing database password: " POSTGRES_PASSWORD
   echo
   export POSTGRES_PASSWORD
   docker run -d --network none --name memocards-postgres-restore \
     -e POSTGRES_DB=memocards -e POSTGRES_USER=memocards_user -e POSTGRES_PASSWORD \
     -v "$restore_volume:/var/lib/postgresql/data" postgres:16-alpine
   unset POSTGRES_PASSWORD
   docker exec memocards-postgres-restore pg_isready -U memocards_user -d memocards
   ```

   Stop on any error and wait for readiness before restoring. Never reuse an existing restore volume or overwrite
   an existing restore container.

3. Restore the dump into the empty target database using `pg_restore` on standard input:

   ```bash
   set -o pipefail
   gunzip -c /opt/memocards/backups/daily/<dump>.sql.gz | docker exec -i memocards-postgres-restore \
     pg_restore -U memocards_user -d memocards --no-owner --no-acl --exit-on-error
   ```

   Replace `<dump>` with the chosen backup name before running this command. Stop if the restore fails; do not
   retry onto a partially restored database. Compare relevant table counts and inspect the restored data while
   the original database still exists. For example, use
   `docker exec memocards-postgres-restore psql -U memocards_user -d memocards -c 'SELECT count(*) FROM <table>'`.

4. If the restored data is correct, stop the temporary container and remove only that container (not its volume).
   Stop the original PostgreSQL service. In the deployment directory create a restore override preserving the
   service name `postgres`, which the app's database URL already uses.

   ```bash
   docker stop memocards-postgres-restore
   docker rm memocards-postgres-restore
   memo_compose stop postgres
   cat > restore-volume.yml <<YAML
   services:
     postgres:
       volumes:
         - restored_data:/var/lib/postgresql/data
   volumes:
     restored_data:
       external: true
       name: "$restore_volume"
   YAML
   restore_compose() {
     docker compose -p memocards-prod -f docker-compose.yml -f docker-compose.infrastructure.yml \
       -f docker-compose.prod.yml -f restore-volume.yml --profile prod "$@"
   }
   restore_compose config --quiet
   restore_compose up -d --no-deps postgres
   docker inspect --format '{{range .Mounts}}{{if eq .Destination "/var/lib/postgresql/data"}}{{.Name}}{{end}}{{end}}' \
     memocards-postgres-prod
   ```

   Compare the reported volume name with `$restore_volume`; do not continue if they differ. The original volume
   remains untouched. After the database reports healthy, run `APP_IMAGE="$current_app_image" restore_compose up -d --no-deps app` and verify
   the app's health and learner smoke tests while inbound traffic remains blocked.

5. If any verification fails, roll back before permitting traffic on the restored database:

   ```bash
   restore_compose stop app postgres
   memo_compose up -d --no-deps postgres
   # Verify the recorded original volume is mounted and PostgreSQL reports healthy.
   APP_IMAGE="$current_app_image" memo_compose up -d --no-deps app
   ```

   This starts the original volume without the restore override; repeat the health and learner checks.
   Keep both volumes for diagnosis. Never use `docker compose down -v` during restore or rollback.
   If the restore succeeds, keep the override in every subsequent Compose invocation and arrange its inclusion
   in deployment and backup operations before resuming automation; otherwise a later deployment can switch back
   to the original volume. Reopen traffic only after this persistence, the mounted volume and the smoke checks
   have all been verified.

Step 3 was run on two throwaway `postgres:16-alpine` containers. The dump came from the command of `backup-db.sh`,
from a database with two tables (3 and 1000 rows). The restore into an empty database gave the same counts. A restore
over existing tables failed as described and passed with `--clean --if-exists`. The revised cutover and rollback commands above were not run on a server. Rehearse them on a
throwaway deployment before using a production backup.

## Data Evolution
- Backward-compatible migrations preferred; index management tracked.
- Large changes: plan with maintenance window.

## Links
- Flyway SQL: [db/migration](../../src/main/resources/db/migration/)
- JDBC adapters: [`*JdbcAdapter`](../../src/main/java/org/apolenkov/application/infrastructure/repository/jdbc/adapter/)
