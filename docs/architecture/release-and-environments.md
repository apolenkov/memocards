# Release and environments

## Environments

| Environment | How it runs | What differs |
|-------------|-------------|--------------|
| local | `make start` (PostgreSQL) and `./gradlew bootRun`, or `make demo` | Direct port 8080; `make demo` seeds demo data |
| dev compose | `docker-compose.dev.yml` | The app and PostgreSQL published on `127.0.0.1`; no Traefik or nginx in front |
| production | `docker-compose.prod.yml`, deployed by Ansible | No published ports; nginx (TLS) in front of Traefik; the monitoring stack from `docker-compose.infrastructure.yml` |

There is no separate staging environment.

## Release flow

- `make jib-push` builds the image with Jib and pushes it to `ghcr.io/apolenkov/memocards`. The pipeline does not
  build or push (see [ci-cd.md](ci-cd.md)).
- Jib tags the image `latest`, the project version (from `git describe` on the last `v*` tag) and, when
  `GITHUB_SHA` is set, the short commit id. `latest` moves with every push, so only the version and
  commit tags identify one build.
- `deploy.yml` pulls the image named by `app_image` and recreates the containers. Without an override that is
  `ghcr.io/apolenkov/memocards:latest`.
- `app_version` in `group_vars/all.yml` has no effect on the image that runs. `env.prod.j2` copies it to `APP_VERSION`
  only when `app_image` has no tag, and the compose image line ignores `APP_VERSION` whenever `APP_IMAGE` is set.

### Known gap: a tagged deploy still starts `latest`

`--extra-vars app_image=ghcr.io/apolenkov/memocards:<tag>` makes `deploy.yml` pull that tag, but the container that
starts is not that tag:

1. `env.prod.j2` splits the value into `APP_IMAGE` (the repository, no tag) and `APP_VERSION` (the tag).
2. `docker-compose.yml` has `image: ${APP_IMAGE:-ghcr.io/apolenkov/memocards:${APP_VERSION:-latest}}`. When `APP_IMAGE`
   is set, `APP_VERSION` is never read.
3. `docker compose up -d --pull always` then starts `ghcr.io/apolenkov/memocards`, which is `latest`.

`setup.yml` renders the same template and ends the same way. Until the template or the compose line changes,
the playbooks cannot pin a version. The usage comment at the top of `deploy.yml` shows the tagged call; it has this gap.

## Rollback

There is no one-command rollback today. A tag passed to `deploy.yml` does not stick (see above), so running it
again with an older tag deploys `latest`.

A manual way, as root in `/opt/memocards` on the server: run the compose command of `deploy.yml` with the full image
name set in the shell.

```bash
APP_IMAGE=ghcr.io/apolenkov/memocards:<tag> docker compose -p memocards-prod \
  -f docker-compose.yml -f docker-compose.infrastructure.yml -f docker-compose.prod.yml \
  --profile prod up -d --pull always --remove-orphans
```

- A shell variable takes precedence over the value in the environment file. `deploy.yml` writes that file with
  mode 0600, hence root.
- A plain `sudo` drops the variables of your shell. Use a root shell or `sudo env APP_IMAGE=... docker compose ...`.
- This was checked only by resolving the `image:` line with `docker compose config`; it was not run on a server.
- The next `deploy.yml` run writes the environment file again and returns the app to `latest`.

### The "automatic rollback" in `deploy.yml`

When a deploy fails, a `rescue` block prints "Initiating Automatic Rollback". It does not restore the previous image.
It saves the name of the running image but only prints it. It runs the same `docker compose up -d --force-recreate`
against the environment file that the failed run has just written, so the same image starts again. After a passed
health check the final message still names the saved image as "Restored image".

Do not rely on that message. Check the image ID of the running container:
`docker inspect --format '{{.Image}}' memocards-app-prod`.

### Images on the server and in `ghcr.io`

- The earlier images stay in `ghcr.io`: no workflow in this repository deletes image tags there.
- Each `deploy.yml` run removes local images of `ghcr.io/apolenkov/memocards`. It deletes all but the last three entries
  of the `docker images` list. Docker prints that list newest first and the playbook does not sort it, so the oldest
  entries stay and the previous release goes first.
- A rollback target therefore has to be pulled from `ghcr.io`.

A rollback does not undo Flyway migrations: a release that changes the schema needs its own down script.

## Cleaning a server: `cleanup-docker.yml`

The playbook is run by hand before a first deployment; nothing in the repository calls it. It deletes, on the host:

- every container and every network whose name contains `memocards`;
- every Docker image that no container uses (`docker image prune -af`), not only this project's;
- the build cache;
- every volume whose name contains `memocards`. With the compose project `memocards-prod` that is the PostgreSQL data
  (`postgres_data`) and the Prometheus, Alertmanager, Loki, Grafana and Promtail volumes.

**The database is gone afterwards.** The dumps from the `backup` role are files in `backup_path`
(`/opt/memocards/backups`) on the host, outside Docker, and the playbook does not touch them; restore as in
[data-lifecycle.md](data-lifecycle.md). Do not run it on a live host without a fresh dump.

## Feature flags

None. Behaviour that differs by environment is set with Spring profiles and environment variables
(see `env.sample`).
