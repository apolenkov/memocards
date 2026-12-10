## Context

Production deployment is a hand-run Ansible playbook. Its variables come from an Ansible Vault file, `secrets.yml`,
whose password is lost. The repository is public. The server address and the secrets are not in the repository: the
inventory and the vault file were local files, and the Mac that held them no longer has either.

Two things must be true after this change:

- Nothing in the repository, its history or its CI logs reveals a secret or the server address.
- A person who holds the age identity can run a playbook and get a deploy without remembering a second password.

## Goals / Non-Goals

**Goals**

- One kind of secret storage: an age file whose private key lives outside the repository.
- One supported way to run any playbook, with the same safety for every playbook.
- A check that runs without the real secrets and catches a broken wrapper, a missing identity or a placeholder.
- A migration runbook that a person can follow on a live server, with no secret printed.

**Non-Goals**

- Automatic deployment from CI. The playbook stays hand-run.
- Changing what the deployment does: the playbooks, roles, rollback and health checks keep their behaviour.
- A new secret store on the server. The server keeps its rendered `.env`, as before.
- Vault, SOPS or a second password in front of age.

## Decisions

### 1. age is the only storage format

The tracked `secrets.yml.age` is a YAML file encrypted with [age](https://age-encryption.org/) to the recipients in
`infrastructure/ansible/age-recipients.txt`. The public key may be public; the identity is not. The identity is the
owner's existing age identity, stored in the private dotfiles and mounted at a path outside this repository. No secret
is stored in GitHub Actions, in the repository variables or in a second Vault.

Why not Ansible Vault again: the password is the thing that was lost. A password file next to the encrypted file is
the same single point of failure. Why not SOPS: it needs a key service or another key file, and age is already the
owner's format in the dotfiles. The repository needs no new service.

### 2. A wrapper decrypts for one run, not into the repository

`scripts/ansible-playbook.sh` decrypts `secrets.yml.age` (and `inventory/hosts.yml.age` when present) into a directory
created with `mktemp -d` and mode `0700`. It passes the secrets file to `ansible-playbook` with `-e @file` and the
inventory with `-i`. A trap removes the directory on exit, including an interrupted run. The playbooks no longer list
`../secrets.yml` in `vars_files`: a raw run fails on an undefined `secret_*` instead of reading a file that nobody
encrypted.

`-e @file` makes the values extra vars. That is deliberate: no file in the repository can shadow them, and a playbook
cannot accidentally read a different copy. The cost is that `-vvv` can print extra vars; the wrapper says so and the
runbook tells the operator not to use `-vvv` with real secrets.

Alternative considered: a custom Ansible vars plugin that decrypts in memory. It avoids a temporary file, but it is
more code in Ansible's plugin path, it is harder to run under `uvx` and it has no advantage for a hand-run deploy.

### 3. The inventory is age-encrypted too

The inventory contains the server address and the SSH key path. The repository is public, and the review rules forbid
publishing host addresses. `inventory/hosts.yml.age` is tracked; `inventory/hosts.yml.example` shows the shape with
reserved example values. The wrapper uses the age file when it exists and a plaintext `hosts.yml` only for a local
run. Plain `hosts.yml` is ignored.

### 4. Variables are named `secret_*`

The `vault_` prefix described the old storage, not the value. The rename is mechanical: `secret_db_password`,
`secret_github_token`, `secret_grafana_admin_password`, `secret_duckdns_token`, `secret_demo_admin_password`,
`secret_demo_user_password`, `secret_test_user_password`. The unused `traefik_dashboard_password_hash` requirement is
dropped; no template or task reads it. The monitoring basic-auth variables stay as they are: the role and
`check-metrics.yml` already use the unprefixed names, and this change does not add a new secret to that path.

### 5. The secrets tool edits, it does not decrypt to stdout

`scripts/ansible-secrets.sh` has four commands:

- `edit [--file PATH] [--template PATH]`: decrypt to a private temporary file, open `$EDITOR`, validate YAML, encrypt
  atomically. A missing file starts from the template. A failed editor or a broken YAML leaves the old file untouched.
- `check`: decrypt and validate the production secrets file without printing a value. It fails on a missing required
  key, an empty value and the placeholder text of the example. It prints key names only.
- `encrypt IN OUT`: encrypt one file to the recipients, for the inventory and for a one-off rotation.
- `recipients`: print the public recipients.

There is no `show` command: a value that must be read goes through the editor, not through the terminal or a log. The
tool never passes a secret on the command line, where it would land in the shell history or in the process list.

### 6. Migration reads live values from the server

The old plaintext values are not on the Mac. They are on the running server in the rendered `.env` and in the files
that the roles wrote. The migration is a human step because it needs SSH access and the owner's identity:

1. Create the inventory from `hosts.yml.example`, put the real host and SSH key path into it, encrypt it with
   `scripts/ansible-secrets.sh encrypt`, and move the plaintext to the Trash.
2. Run `scripts/ansible-secrets.sh edit` and fill the values read from the server: `DB_PASSWORD` and the demo/test
   passwords from `/opt/memocards/.env`, the DuckDNS token from the generated update script, the Grafana admin password
   from `.env`, and an optional GHCR token (the package is public, so an empty value is valid).
3. Run `scripts/ansible-secrets.sh check`, then `scripts/ansible-playbook.sh playbooks/deploy.yml --check` and a real
   deploy of the image `0.10.0` or the current digest.

The runbook lists the exact read commands. None of them prints a value into the chat: the operator pipes a value into
the editor, or reads it from a file with a command whose output is not shared.

### 7. The check uses a throwaway identity

`scripts/check-ansible-age.sh` generates an age key pair in a temporary directory, encrypts dummy secrets, and runs the
real scripts against it. It checks four things:

- `ansible-secrets.sh check` accepts valid dummy values and rejects a placeholder or a missing key.
- `ansible-playbook.sh` decrypts and a small playbook sees the dummy value.
- A wrong or missing identity fails before `ansible-playbook` starts.
- The encrypted file and the output contain no dummy plaintext.

The check runs in the `docker-compose-validation` job of `pr.yml` after `age` is installed. It does not need the real
identity, the real secrets or a server.

## Risks / Trade-offs

- **Verbose logs.** Ansible `-vvv` can print the extra vars, as it could print vaulted vars before. The wrapper and the
  runbook say not to use it with real secrets. A future custom vars plugin could avoid this, at the cost of more code.
- **Plaintext during a run.** The decrypted file exists in a private temporary directory while `ansible-playbook` runs.
  A crash of the machine before the trap leaves it in `$TMPDIR`. The directory is `0700`, `mktemp` names it randomly,
  and the runbook says to use a machine the owner controls. This is the same exposure as a decrypted `.env` on the
  server, but shorter.
- **One identity.** Losing the age identity loses the ability to deploy, as losing the Vault password did. The identity
  is in the private dotfiles, which are backed up; the runbook says to test a decrypt after a restore. A second
  recipient can be added with `encrypt` without changing the secrets.
- **A public encrypted file.** The ciphertext is public. age is designed for that, but the security now rests on the
  identity and on the passphrase of the backup that holds it. The identity is not in this repository.
- **The first deploy still needs a person.** No agent can invent the live DB password or the DuckDNS token. The change
  removes the lost password from the path, not the need for the owner's access.

## Migration Plan

1. The owner or an agent with the owner's identity creates the inventory and the secrets file with the runbook in
   `infrastructure/ansible/README.md`.
2. `scripts/ansible-secrets.sh check` passes.
3. `scripts/ansible-playbook.sh playbooks/deploy.yml --check` checks the connection, the secrets, the inventory and the
   free disk space without changing anything. The existing `.env` and containers stay as they are.
4. A real deploy with `--extra-vars "app_version=0.10.0"` recreates the containers. If it fails, the existing
   automatic rollback restores the previous image and files.
5. Remove the old local `secrets.yml`, `.vault_pass` and `hosts.yml` from every machine that still has them; they are
   no longer read. Do not commit them.

Rollback of this change is a revert of the commit: the old playbooks want a plaintext `secrets.yml` again, which nobody
can produce without the Vault password. So a rollback is only useful before the old files are gone; after the
migration, forward is the only path. This is acceptable because the old path is already broken.

## Open Questions

- Which SSH key and host does the owner want in the inventory? The example uses `~/.ssh/vps_key` because that is the
  key in the private dotfiles; the address is not in the repository.
- Should the DuckDNS update move to a token issued for this deployment? Not in this change; the existing token keeps
  working until the owner rotates it.
