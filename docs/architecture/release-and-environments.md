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
- `deploy.yml` pulls the image `app_image_ref` and recreates the containers. The variable is built in
  `infrastructure/ansible/inventory/group_vars/all.yml`: the tag or digest in `app_image` if it has one, otherwise
  `app_version`, otherwise `latest`. Without an override that is `ghcr.io/apolenkov/memocards:latest`.
- To pin a release, pass `--extra-vars "app_version=<tag>"` or
  `--extra-vars "app_image=ghcr.io/apolenkov/memocards:<tag>"`. A tag in `app_image` wins over `app_version`.
- `env.prod.j2` writes the whole reference into `APP_IMAGE` and `docker-compose.yml` runs it. The template no
  longer writes `APP_VERSION`: compose reads it only when `APP_IMAGE` is unset. `env.sample` sets `APP_IMAGE`, so a
  local run reads `APP_VERSION` only after that line is removed. An `.env` written by an earlier version of the
  template has `APP_IMAGE` without a tag and starts `latest` until `deploy.yml` writes it again.
- `scripts/check-image-tag.sh` guards this path and runs in the `docker-compose-validation` job of `pr.yml`. It renders
  the template with Ansible and lets `docker compose` resolve the image of the app service. Seven combinations of
  `app_image` and `app_version` are covered, among them a digest and a registry with a port.

## Rollback

Run `deploy.yml` again with the earlier tag, from `infrastructure/ansible/playbooks`:

```bash
ansible-playbook -i ../inventory/hosts.yml deploy.yml --ask-vault-pass --extra-vars "app_version=<tag>"
```

- The tag must exist in `ghcr.io`. A full run and a run with `--tags deploy` pull the image before they write `.env`, so
  a tag that does not exist stops the play with `.env` unchanged. A run with `--tags config` writes `.env` without
  the pull.
- `--extra-vars "app_image=ghcr.io/apolenkov/memocards:<tag>"` does the same. A digest
  (`ghcr.io/apolenkov/memocards@sha256:<hex>`) also works and cannot move, unlike a tag.
- The rollback holds until the next run. A `deploy.yml` or `setup.yml` run without `app_version` deploys the value
  from `group_vars/all.yml`, which is `latest`, and writes `.env` again. To keep a version, set `app_version` there
  or pass it every time. Do not put a tag into `app_image` in that file: it wins over `app_version` and would
  override the rollback.
- Afterwards, `docker inspect --format '{{.Config.Image}}' memocards-app-prod` shows the reference the container was
  created from.
- The check above covers the template and the compose files. It was not run against a server: the pull from
  `ghcr.io` and the start of an older image were not exercised. The order of the pull and the `.env` write is read
  from the playbook, not run.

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
