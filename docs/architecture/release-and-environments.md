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
- `deploy.yml` pulls the image and recreates the containers. `app_version` defaults to `latest`; set it to a
  version tag for a production deploy that can be repeated.

## Rollback

Deploy the previous version tag again with `app_version`. The earlier images stay in `ghcr.io`. Once `cleanup-docker.yml`
has run, the server no longer has them and pulls them again. A rollback does not undo Flyway
migrations: a release that changes the schema needs its own down script.

## Feature flags

None. Behaviour that differs by environment is set with Spring profiles and environment variables
(see `env.sample`).
