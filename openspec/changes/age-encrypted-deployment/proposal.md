## Why

The Ansible Vault password of the production stand is lost. The encrypted `secrets.yml` cannot be opened, so
`ansible-playbook --ask-vault-pass` no longer deploys anything. The repository is public: plaintext secrets and the
server address cannot be committed, and a new password-protected Vault would only move the same problem to another
password. The deployment needs a storage format whose key is held outside the repository and can be backed up with the
owner's other secrets.

## What Changes

- Replace Ansible Vault with age. The tracked files are `infrastructure/ansible/secrets.yml.age` and
  `infrastructure/ansible/inventory/hosts.yml.age`; their plaintext variants are ignored and never committed.
- Add `scripts/ansible-secrets.sh` to create, edit and check an age file without printing values, and
  `scripts/ansible-playbook.sh` to decrypt secrets and inventory into a private temporary directory, run any
  playbook, and remove the plaintext on exit.
- Remove `vars_files: ../secrets.yml` from the playbooks. The wrapper passes the decrypted values as extra vars, so a
  raw `ansible-playbook` run cannot silently read a stale plaintext file.
- Rename the `vault_*` variables to `secret_*`, update the templates, roles, tests and documentation, and drop the
  unused `traefik_dashboard_password_hash` requirement.
- Add `scripts/check-ansible-age.sh`: a check with a throwaway age identity and dummy values that proves the wrapper
  decrypts, the secrets tool rejects placeholders, a missing identity fails closed, and no plaintext reaches the
  repository or the output. The check runs in the pull request workflow.
- Document the one-time migration: read the live values from the running server without printing them, enter them
  through the editor of the secrets tool, encrypt the inventory, then run the first deploy.

## Capabilities

### New Capabilities

- `deployment`: how production secrets and the server address are stored, how a playbook run gets them, and what the
  repository refuses to accept.

### Modified Capabilities

None.

## Impact

- Deployment tooling only: `scripts/`, `infrastructure/ansible/`, the architecture notes and the pull request
  workflow. No application code, no database migration, no server action.
- The first real deployment still needs the owner: the server address, SSH access and the live secret values are not in
  the repository and cannot be reconstructed from it. The age identity stays in the private dotfiles.
- The GHCR image is public, so `secret_github_token` is optional and may stay empty.
