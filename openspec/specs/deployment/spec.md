# deployment Specification

## Purpose

Protect deployment secrets and validate the deployment workflow without live credentials.

## Requirements

### Requirement: Secrets are stored only in age

The repository SHALL store production secrets only in an age-encrypted YAML file. It SHALL NOT store a plaintext
secrets file, an Ansible Vault file or a Vault password. The encrypted file SHALL be tracked so that a fresh clone can
deploy with the identity alone.

#### Scenario: A fresh clone has no plaintext secret

- **WHEN** the repository is cloned without the identity
- **THEN** it contains no plaintext secret and no file that the wrapper would run with placeholder values

#### Scenario: A plaintext secret is ignored

- **WHEN** an operator creates `secrets.yml` next to the age file
- **THEN** Git ignores it and the wrapper keeps using the age file

### Requirement: The supported command fails closed

The supported command SHALL refuse to start `ansible-playbook` when the identity, the secrets file or the inventory is
missing or unreadable, and SHALL remove the decrypted files when the run ends or is interrupted.

#### Scenario: No identity

- **WHEN** the wrapper runs without a readable age identity
- **THEN** it exits before `ansible-playbook` starts, names the missing identity path and prints no secret

#### Scenario: A run ends

- **WHEN** `ansible-playbook` exits, successfully or not
- **THEN** the temporary directory with the decrypted secrets and inventory is removed

### Requirement: The secrets tool validates without revealing

The secrets tool SHALL validate the decrypted YAML, required keys and placeholder values, and SHALL print only key
names and a verdict. It SHALL NOT print a secret value or pass one as a command line argument. A failed edit SHALL
leave the previous encrypted file untouched.

#### Scenario: A placeholder is present

- **WHEN** the secrets file still contains a value from `secrets.yml.example`
- **THEN** `check` fails and names the key, not the value

#### Scenario: A required key is missing

- **WHEN** a required `secret_*` key is absent
- **THEN** `check` fails and names the key

### Requirement: The deployment check runs without real secrets

The pull request check SHALL prove the age round trip, the wrapper, the fail-closed path and the absence of plaintext
with a throwaway identity and dummy values. It SHALL NOT need the production identity, the production secrets or a
server.

#### Scenario: The check runs on a clean runner

- **WHEN** the check runs on a runner with `age`, `python3` and ansible-core
- **THEN** it passes with a generated key pair and fails when the wrapper or the secrets tool is broken
