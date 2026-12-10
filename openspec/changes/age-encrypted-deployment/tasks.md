## 1. Storage and tooling

- [ ] 1.1 Add `scripts/ansible-secrets.sh`: `edit`, `check`, `encrypt` and `recipients`; private temporary files, atomic
  replacement, YAML validation, placeholder detection, no value in the output or on a command line.
- [ ] 1.2 Add `scripts/ansible-playbook.sh`: find a readable age identity, decrypt the secrets and the inventory when
  the age inventory exists, run `ansible-playbook` from `infrastructure/ansible`, and remove the temporary directory on
  exit and on a signal.
- [ ] 1.3 Add `infrastructure/ansible/age-recipients.txt` with the owner's public age recipient, and
  `infrastructure/ansible/inventory/hosts.yml.example` with reserved example values.
- [ ] 1.4 Update `infrastructure/ansible/.gitignore` and the repository `.gitignore`: ignore plaintext secrets and
  inventory, keep the age files tracked, keep the old `.vault_pass` ignored so a stray file cannot be committed.

## 2. Playbooks and variables

- [ ] 2.1 Remove `vars_files: ../secrets.yml` from `deploy.yml`, `setup.yml`, `backup-manual.yml`,
  `cleanup-docker.yml` and `diagnostics.yml`; update their usage comments to the wrapper.
- [ ] 2.2 Rename every `vault_*` variable to `secret_*` in the roles, templates, group vars, checks and docs. Drop the
  unused `traefik_dashboard_password_hash` requirement from `setup.yml` and the secrets example; make the GHCR token
  optional.
- [ ] 2.3 Replace the `stat` of `../secrets.yml` in `setup.yml` with an assert on the required `secret_*` variables and
  a message that points to `scripts/ansible-secrets.sh edit`.
- [ ] 2.4 Remove `vault_password_file` from `ansible.cfg`.

## 3. Checks

- [ ] 3.1 Add `scripts/check-ansible-age.sh` with a throwaway age identity: valid and invalid secrets, a run through
  the wrapper, a missing identity, and no plaintext in the encrypted file or the output.
- [ ] 3.2 Update `scripts/check-deploy-flow.sh` and `scripts/check-monitoring-diagnostics.sh`: pass the example values
  with `-e @` instead of a `secrets.yml` copy; remove the `vars_files` from the test play.
- [ ] 3.3 Update `scripts/check-image-tag.sh` to the `secret_*` dummy names.
- [ ] 3.4 Add the new check to `.github/workflows/pr.yml` and install `age` in that job.
- [ ] 3.5 Run `scripts/check-ansible-age.sh`, `scripts/check-deploy-flow.sh`,
  `scripts/check-monitoring-diagnostics.sh`, `scripts/check-image-tag.sh` and `scripts/check-command-shell-syntax.sh`
  locally; record the counts.

## 4. Documentation

- [ ] 4.1 Add `infrastructure/ansible/README.md`: one-time inventory and secrets setup, the deploy and rollback
  commands, the migration read commands, rotation, identity recovery and the "do not use -vvv" warning.
- [ ] 4.2 Update `docs/architecture/release-and-environments.md`, `ci-cd.md`, `security.md`, `data-lifecycle.md` and
  both READMEs: no `--ask-vault-pass`, no Ansible Vault, the wrapper is the supported path.
- [ ] 4.3 Update `secrets.yml.example` for the age format and the `secret_*` names.

## 5. Finish

- [ ] 5.1 `openspec validate age-encrypted-deployment --strict` passes.
- [ ] 5.2 All local checks pass and the PR is pushed; CI is green.
- [ ] 5.3 The card records the result, the PR link and what remains for the owner.
