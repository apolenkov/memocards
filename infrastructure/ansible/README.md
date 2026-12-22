# Ansible deployment: age secrets and inventory

The production stand is deployed by hand. Secrets and the server address belong in two age-encrypted files. The repository
does not have them yet: they are added by the one-time migration below, and until then the wrapper refuses to start.

| File | Contains | Plaintext variant (ignored) |
|------|----------|-----------------------------|
| `secrets.yml.age` | DB, Grafana, DuckDNS, demo and test passwords | `secrets.yml` |
| `inventory/hosts.yml.age` | server address, SSH key path, domain | `inventory/hosts.yml` |

The private age identity is not in this repository. It is in the private dotfiles and is available on the owner's Mac at
one of these paths, in this order:

1. `$AGE_IDENTITY`, when set.
2. `~/.config/age/memocards.txt`.
3. `~/.config/chezmoi/age-identity.txt` (the chezmoi-managed identity).
4. `~/.config/age/keys.txt`.

The public recipients are in `age-recipients.txt`. Anyone may read them; nobody can decrypt without the identity.

## Run a playbook

From the repository root:

The scripts run TypeScript files with Node.js (version in `.nvmrc`), so `node` and `npm` must be on PATH.
Keep the `--` in the commands: without it npm takes the options for itself. The wrapper then refuses the long options of
`ansible-playbook`, such as `--check`, `--diff` or `--inventory`. It cannot see `--verbose` and the short options `-C`,
`-e`, `-l`, `-t` and others: without `--` a lost `-C` turns a trial run into a real deploy, and a lost
`-e app_version=0.10.0` deploys the default version.

```bash
npm run ansible:playbook -- playbooks/deploy.yml --extra-vars "app_version=0.10.0"
npm run ansible:playbook -- playbooks/deploy.yml --check
npm run ansible:playbook -- playbooks/diagnostics.yml          # state of the application, PostgreSQL and monitoring
npm run ansible:playbook -- playbooks/deployment-history.yml   # the last deployments
npm run ansible:playbook -- playbooks/backup-manual.yml --extra-vars "backup_type=weekly"
```

The wrapper decrypts both files into a private temporary directory, runs `ansible-playbook` with them, and removes
them on exit or on a signal. It refuses to start when the identity, the secrets file or the inventory is missing.

Do not run `ansible-playbook` directly. The playbooks no longer read a secrets file; they expect the `secret_*`
variables from the wrapper. Do not pass `-vvv` or `--diff` with real values: Ansible prints extra vars at that
verbosity and the rendered `.env` (with passwords) in a diff.

## Edit a secret

```bash
npm run ansible:secrets -- edit          # opens the private temporary copy in $EDITOR
npm run ansible:secrets -- check         # names missing keys and placeholders, never values
```

`edit` validates the YAML and the required keys, then encrypts to a temporary file and replaces `secrets.yml.age`
atomically. A failed editor or a broken YAML leaves the previous file untouched. `check` fails on a missing required key,
an empty value and any value that still carries `your_`, `changeme`, `placeholder` or `example_`.

Required keys:

- `secret_db_password`
- `secret_grafana_admin_password`
- `secret_duckdns_token`
- `secret_demo_admin_password`
- `secret_demo_user_password`
- `secret_test_user_password`

`secret_github_token` is optional: the GHCR package is public and an empty value means an anonymous pull.

## One-time migration from the lost Ansible Vault

The old Vault password is gone and the Mac has no plaintext copy. The live values are on the running server. This part
needs a person with SSH access and the owner's age identity; an agent must not run it unattended.

### 1. Create the inventory

1. Copy the example and fill the real host, domain and SSH key path:
   `cp infrastructure/ansible/inventory/hosts.yml.example infrastructure/ansible/inventory/hosts.yml`
2. Encrypt it:
   `npm run ansible:secrets -- encrypt infrastructure/ansible/inventory/hosts.yml infrastructure/ansible/inventory/hosts.yml.age`
3. Move the plaintext `hosts.yml` to the Trash. It is ignored by Git, but it should not stay on disk.

### 2. Read the live values from the server

Open a root shell on the server and read the current rendered values. Do not paste them into a chat, an issue, a commit
or a terminal that records history. The files are already on the server; no value is written by this step.

| Secret | Where the running stand keeps it |
|--------|----------------------------------|
| `secret_db_password` | `DB_PASSWORD` in `/opt/memocards/.env`; the same value is in the `memocards-postgres-prod` container environment |
| `secret_grafana_admin_password` | `GRAFANA_ADMIN_PASSWORD` in `/opt/memocards/.env` |
| `secret_demo_admin_password` | `DEMO_ADMIN_PASSWORD` in `/opt/memocards/.env` |
| `secret_demo_user_password` | `DEMO_USER_PASSWORD` in `/opt/memocards/.env` |
| `secret_test_user_password` | `TEST_USER_PASSWORD` in `/opt/memocards/.env` |
| `secret_duckdns_token` | `/root/.duckdns_credentials.ini` and `/usr/local/bin/duckdns-update.sh` |
| `secret_github_token` | Not needed; leave empty unless the GHCR package becomes private |

If a value is missing from `.env`, the rendered file was written by an older template. The same password is in the
container that uses it; for PostgreSQL, read `POSTGRES_PASSWORD` from the container environment instead of inventing a
new one. A new password for an existing database volume breaks the connection.

### 3. Put the values into the age file

On the Mac, with the identity available:

```bash
npm run ansible:secrets -- edit
```

The editor opens the example template. Replace every placeholder with the live value, save, and exit. The tool encrypts
the file and prints only `ok: updated ...`.

Then:

```bash
npm run ansible:secrets -- check
```

### 4. Verify without changing the server

```bash
npm run ansible:playbook -- playbooks/deploy.yml --check --extra-vars "app_version=0.10.0"
```

`--check` checks the connection, the secrets, the inventory and the preflight for real: `df` and `docker info` still
run, because they only read state. The deploy block is skipped, so no image is pulled and no container, file or
symlink is touched. A connection or variable error stops here, before anything changes. The summary says
`Check Mode: No Changes Were Made` instead of the deployment report.

### 5. Deploy

```bash
npm run ansible:playbook -- playbooks/deploy.yml --extra-vars "app_version=0.10.0"
```

The playbook pulls the image, writes `.env`, recreates the containers and keeps the previous image for the automatic
rollback. If the health checks fail, the rescue block restores the previous `.env`, `docker-compose.yml` and image.

### 6. Remove the old files

After a successful deploy, move the old plaintext files to the Trash on every machine that still has them:

- `infrastructure/ansible/secrets.yml`
- `infrastructure/ansible/.vault_pass`
- `infrastructure/ansible/inventory/hosts.yml`

They are no longer read. Do not commit them.

## Rotate a secret

1. Change the value in the editor (`npm run ansible:secrets -- edit`).
2. Run the playbook that writes the file which uses it: `setup.yml` for the DuckDNS token and the database, `deploy.yml`
   for the application `.env`.
3. For a database password, change it in PostgreSQL first, then in the age file and the deploy; otherwise the running
   application loses the connection. This is a server action: plan it, do not run it as part of a routine deploy.

## Recover the age identity

The identity is the only key. If it is lost, the age files cannot be decrypted and the secrets must be read from the
server and encrypted again under a new identity. The private dotfiles hold the identity; after restoring them on a new
Mac, test the round trip before a deploy:

```bash
npm run ansible:secrets -- check
```

To add a second recipient without changing the secrets, edit `age-recipients.txt`, then run `edit` once: the tool
re-encrypts the file to every recipient in the list. Keep the old recipient until the new key is proven.

## What still needs a person

- The server address, the SSH key and the live secret values. They are not in the repository and cannot be reconstructed
  from it.
- The first real deploy and the removal of the old local files.
- A database password rotation, because it changes the running database.
