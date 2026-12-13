#!/usr/bin/env bash
# Checks the age-encrypted deployment path with a throwaway key: ansible-secrets.sh (encrypt, check, edit) and
# ansible-playbook.sh, without the real identity, the real secrets or a server. The logic and its description are
# in check-ansible-age.ts, run by Node.js (version in .nvmrc).
#
# Usage: scripts/check-ansible-age.sh
# Needs: Node.js, age, age-keygen, python3 with PyYAML, and ansible-core (found on PATH, or run through uvx or pipx).
exec node "$(dirname "${BASH_SOURCE[0]}")/check-ansible-age.ts" "$@"
