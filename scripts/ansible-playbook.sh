#!/usr/bin/env bash
# Runs any Ansible playbook with the age-encrypted production secrets and inventory.
# The logic and the full description are in ansible-playbook.ts, run by Node.js (version in .nvmrc); run this script
# without arguments for the usage.
#
# Usage:
#   scripts/ansible-playbook.sh PLAYBOOK [ansible-playbook arguments...]
#
# Do not pass -vvv or --diff with real secrets: Ansible prints extra vars at that verbosity and the rendered .env in a
# diff.
exec node "$(dirname "${BASH_SOURCE[0]}")/ansible-playbook.ts" "$0" "$@"
