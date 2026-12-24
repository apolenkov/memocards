# Release and environments

## Environments

| Environment | How it runs | What differs |
|-------------|-------------|--------------|
| local | `make start` (PostgreSQL) and `./gradlew bootRun`, or `make demo` | Direct port 8080; `make demo` seeds demo data |
| dev compose | `docker-compose.dev.yml` | The app and PostgreSQL published on `127.0.0.1`; no Traefik or nginx in front |
| production | `docker-compose.prod.yml`, deployed by Ansible | No published ports; nginx (TLS) in front of Traefik; the monitoring stack from `docker-compose.infrastructure.yml` |

There is no separate staging environment.

## Secrets and the server address

Production secrets belong in `infrastructure/ansible/secrets.yml.age`, encrypted with [age](https://age-encryption.org/)
to the public recipients in `infrastructure/ansible/age-recipients.txt`. The inventory with the server address belongs
in `inventory/hosts.yml.age`. The repository has neither file yet: they are added by the
[one-time migration](../../infrastructure/ansible/README.md#one-time-migration-from-the-lost-ansible-vault), and until then the
wrapper below refuses to start. Git ignores the plaintext variants. The private age identity stays outside the
repository, in the private dotfiles.

Run every playbook through the wrapper, from the repository root:

```bash
node scripts/deploy/ansible-playbook.ts playbooks/deploy.yml --extra-vars "app_version=0.10.0"
node scripts/deploy/ansible-playbook.ts playbooks/diagnostics.yml
```

The wrapper decrypts the secrets and the inventory into a private temporary directory, passes them to `ansible-playbook`
and removes them on exit. A raw `ansible-playbook` run no longer reads a `secrets.yml`: the playbooks expect the
`secret_*` extra vars and fail on an undefined value. `-vvv` prints extra vars and `--diff` prints the rendered `.env`,
so do not use either with real secrets.

Create or change a secret without printing it:

```bash
node scripts/deploy/ansible-secrets.ts edit
node scripts/deploy/ansible-secrets.ts check
```

`edit` opens a private temporary copy, validates the YAML and encrypts it atomically. `check` names missing keys and
placeholder values, never their values. The one-time migration from the old Vault and the live server values is in
[infrastructure/ansible/README.md](../../infrastructure/ansible/README.md).

## Release flow

- `make jib-push` builds the image with Jib and pushes it to `ghcr.io/apolenkov/memocards`. The pipeline does not
  build or push (see [ci-cd.md](ci-cd.md)).
- `make jib-push` refuses a working tree with changed tracked files: the version would end in `-dirty`.
  `npm run check:jib-push` checks this: it is part of `npm run check`. The `pr.yml` job that also runs it is disabled on GitHub.
- Jib tags the image `latest`, the project version (from `git describe` on the last `v*` tag) and, when
  `GITHUB_SHA` is set, the short commit id. `latest` moves with every push, so only the version and
  commit tags identify one build.
- `deploy.yml` pulls the image `app_image_ref` and recreates the containers. The variable is built in
  `infrastructure/ansible/inventory/group_vars/all.yml`: the tag or digest in `app_image` if it has one, otherwise
  `app_version`, otherwise `latest`. Without an override that is `ghcr.io/apolenkov/memocards:latest`.
- To pin a release, pass `--extra-vars "app_version=<tag>"` or
  `--extra-vars "app_image=ghcr.io/apolenkov/memocards:<tag>"`. A tag in `app_image` wins over `app_version`.
- `env.prod.j2` writes the whole reference into `APP_IMAGE` and `docker-compose.yml` runs it. The template no
  longer writes `APP_VERSION`: compose reads it only when `APP_IMAGE` is unset. `.env.example` sets `APP_IMAGE`, so a
  local run reads `APP_VERSION` only after that line is removed. An `.env` written by an earlier version of the
  template has `APP_IMAGE` without a tag and starts `latest` until `deploy.yml` writes it again.
- `npm run check:image-tag` guards this path: run it on your computer. It is also a step of the
  `docker-compose-validation` job of `pr.yml`, which is disabled on GitHub. The command renders
  the template with Ansible and lets `docker compose` resolve the image of the app service. The cases combine `app_image`
  and `app_version`, among them a digest, a registry with a port, and tags with dots and hyphens. It also checks that
  `APP_IMAGE` in the process environment outranks the `.env` file, which the automatic rollback relies on.
- `npm run check:image-trim` is a step of the same job and part of `npm run check`. It evaluates the choice of the local images that `deploy.yml`
  and the role `app` remove, for sample outputs of `docker images`. It runs the shared tasks `tasks/trim-images.yml`
  against a fake docker and checks which images `docker rmi` gets. An `image_keep_count` below 1 or not a number never
  selects the newest image.
- `npm run check:container-wait`, `npm run check:rollback`, `npm run check:deploy-flow`,
  `npm run check:monitoring-diagnostics` and `npm run check:command-shell-syntax` run in the same job, all inside `npm run check`. They are described under the automatic rollback.

## Rollback

Run `deploy.yml` again with the earlier tag, from the repository root:

```bash
node scripts/deploy/ansible-playbook.ts playbooks/deploy.yml --extra-vars "app_version=<tag>"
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
- The check above covers the template and the compose files. A local stand on 2026-12-08 went further with two
  published images: it rendered `env.prod.j2` with `app_version` and ran `docker compose up --pull always` for the app
  service. The older tag started the older digest while `latest` pointed to the newer one. Then the newer, the older and the
  newer tag again each started its own digest. The older image became healthy on a database that the newer one had
  migrated; its features were not tested there. Only the arm64 images ran. Not run: `deploy.yml` itself and a server. The order of
  the pull and the `.env` write is read from the playbook, not run.

### The automatic rollback in `deploy.yml`

The play writes the new `docker-compose.yml` and the new `.env` before the deploy block. Both copy tasks keep a backup
of the old file when the content changes. Before it pulls, the block saves the name and the ID of the image that the
app container runs. When a later task fails, the `rescue` block imports `tasks/rollback.yml`, which does four things:

1. It puts the backups of the old `.env` and the old `docker-compose.yml` back. A file whose content did not change has
   no backup and stays as it is.
2. It runs `docker compose up -d --force-recreate` with `APP_IMAGE` set to the saved ID in the process environment.
   That variable outranks `.env`, so the old image starts even when `.env` still names the failed release. There is
   no `--pull`: an ID cannot be pulled.
3. When `docker compose` succeeded, it waits for the health of the container and for an HTTP answer. Neither wait fails the
   play, so the summary is always printed.
4. It fails the play with a summary. The first line says `completed`, `FAILED` or `was NOT ATTEMPTED`. After a
   `completed` the message names the saved image as "Restored image".

- The ID is used because a tag such as `latest` points to another image after the pull. After a rollback
  `docker inspect --format '{{.Config.Image}}' memocards-app-prod` shows `sha256:...` instead of a tag. The next
  normal deploy sets the tag again.
- The backups pile up next to the files, one for each change. The playbook does not delete them.
- On a first deploy no container runs, so there is nothing to restore and the block does not roll back. The summary
  says `was NOT ATTEMPTED` and asks for manual work. An HTTP answer without a started rollback does not count as success.
- The rollback counts as `completed` when `docker compose` started the previous image without an error and the container is
  healthy or the HTTP check answers 200. After a failed `docker compose` the summary says `FAILED` and shows the exit code.
  The health is not asked then: the container that is up may be the one of the failed deploy.
- The container state waits of `deploy.yml` for PostgreSQL, Traefik and the application container use the shared
  `tasks/wait-container.yml`. It runs `docker inspect` without a shell, keeps the
  last state of the container in `wait_results` by container name, and fails the play when that state is not the
  expected one. A failed wait starts the rollback. The Traefik wait and the waits in the rescue only record the state. The
  Docker health wait of the application is a shell loop of its own; a task after it fails the deploy when the container is
  neither healthy nor running. A failed HTTP check does not start the rollback.
- The PostgreSQL wait is a gate of 90 seconds: 30 tries, 3 seconds apart. The healthcheck in `docker-compose.yml` has an
  interval of 10 seconds and a start period of 30 seconds by default (`POSTGRES_HEALTHCHECK_START`). The 90 seconds are a
  margin over those two numbers; the time to `healthy` was not measured on a server.
- `npm run check:container-wait` runs the wait against a fake docker. A healthy, a slow, an unhealthy and a missing
  container, and the status field, are covered, with the number of `docker inspect` calls for each.
- `npm run check:rollback` runs `tasks/rollback.yml` against a fake docker and a local HTTP server, with real backup
  files. It checks that both files are back before `docker compose` starts the old image by ID. It also checks the text of
  each summary, a first deploy, and a failing `docker compose` (with an unhealthy container, with a healthy one, and with an HTTP answer while docker cannot tell the health). The cases start with the record that the failed deploy left in `wait_results`. The variable `ROLLBACK_TASKS` runs the same cases against another file.
- `npm run check:deploy-flow` runs the whole `deploy.yml` on a copy of the playbooks against a fake docker and a stub of
  the image pull. Eight cases are covered: a healthy deploy, a PostgreSQL that never gets healthy with and without an image
  that ran before, a restarting container, two runs limited by tags, and Grafana that never gets healthy or is switched off.
  It also checks the backups and the files that the rescue block restores.
- The Grafana check of `deploy.yml` and the three waits of the role `monitoring` (Docker Socket Proxy, Grafana, Traefik) use
  the same `tasks/wait-container.yml` with `wait_required: false`: they only inform. The summary of the role shows
  the state that was seen (`healthy`, `running`, `starting`, `unhealthy`, `restarting` or `unavailable`); the summary line of
  `deploy.yml` says `READY`, `NOT READY` or `DISABLED` for Grafana. Traefik has no healthcheck and is read by its status. The
  route check of the role carries the extra tag `routes`, so a test can skip it.
- `npm run check:monitoring-diagnostics` runs the waits and the summary of the role `monitoring` and the whole
  `playbooks/diagnostics.yml` against a fake docker with a fake `ss` and no `netstat`. The fake docker takes exactly the
  arguments docker takes. The tasks of `diagnostics.yml` that need a pipe or a fallback on the host use the shell module with bash;
  those with a pipe set `pipefail`. The environment task shows only the variables that start with `DB_`, `APP_`, `SERVER_` or `MANAGEMENT_`, and
  replaces the value of every one whose name holds `PASS`, `SECRET`, `TOKEN`, `KEY` or `CRED` (upper case) with stars; the
  test puts a password, a short password name, credentials, a key and a token into the fake environment and checks that
  none of them reaches the output. A secret inside the value of another variable (a `DB_URL` with a password in it) is
  not masked; no such variable is set today. A local server answers for Prometheus, Loki and Grafana. The last task of
  `diagnostics.yml` fails the play when Prometheus has no container CPU series with Compose labels; the test covers series,
  an empty result and a Prometheus that does not answer.
- `npm run check:command-shell-syntax` finds `$(...)`, `||`, `&&`, `|`, `;`, `>` and `2>` in a command task of every yml
  file under `infrastructure/ansible` (templates, inventory and secrets excluded). The command module starts no shell, so such
  text reaches the program as arguments. Use the shell module when a task needs a shell. The quoted text after `sh -c` or
  `bash -c` is not read: there it is one argument of the shell that docker starts; the same operators outside the quotes
  are reported. A second rule finds a shell task that uses `pipefail`, `{1..30}`, `[[` or `<(` without
  `executable: /bin/bash`: Ansible then runs `/bin/sh`, which is dash on Debian and Ubuntu. The script is a text net, not a
  parser: `|`, `>` and `>>` count only with a space on both sides and `;` only before a space or at the end of the line,
  so `docker ps >/tmp/x` or `a;b` is not found.
- The block was not run against a server. Checked: `docker compose` starts an image from an ID in `APP_IMAGE`, and the
  variable wins over an env file that names another image (a throwaway project, two images).
  The command `npm run check:image-tag` repeats the precedence on the real compose files. Not run: a real Docker, a
  real health state, and the pull from `ghcr.io`.

### Images on the server and in `ghcr.io`

- The earlier images stay in `ghcr.io`: no workflow in this repository deletes image tags there.
- Each `deploy.yml` run and each run of the role `app` removes local images of `ghcr.io/apolenkov/memocards`. Both import
  `tasks/trim-images.yml`. They keep the three newest by creation time (`image_keep_count`) and the image that ran before
  the run. The role reads that image before `Deploy application services`. An image ID with several tags counts once. The
  choice is the variable `images_to_remove` in `group_vars/all.yml`; `npm run check:image-trim` checks it.
- Docker refuses to remove an image that a running container uses. The playbook accepts that refusal (exit code 1),
  so a rollback to an old tag keeps the image it just started.
- A rollback target older than the three newest has to be pulled from `ghcr.io`.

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
(see `.env.example`).
