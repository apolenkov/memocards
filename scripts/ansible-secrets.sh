#!/usr/bin/env bash
# Creates, edits and checks the age-encrypted deployment files without printing a secret.
# The logic and the full description are in ansible-secrets.ts, run by Node.js (version in .nvmrc).
#
# Usage:
#   scripts/ansible-secrets.sh edit [--file PATH] [--template PATH]
#   scripts/ansible-secrets.sh check [--file PATH]
#   scripts/ansible-secrets.sh encrypt IN OUT
#   scripts/ansible-secrets.sh recipients
exec node "$(dirname "${BASH_SOURCE[0]}")/ansible-secrets.ts" "$0" "$@"
