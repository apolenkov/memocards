#!/usr/bin/env bash
# Finds Ansible tasks whose shell text does not match the module that runs it: shell syntax in a command task, and
# bash syntax in a shell task without executable: /bin/bash. The logic and its description are in
# check-command-shell-syntax.ts, run by Node.js (version in .nvmrc).
#
# Usage: scripts/check-command-shell-syntax.sh [file ...]
# Without arguments it checks every yml file under infrastructure/ansible except templates, inventory and secrets.
exec node "$(dirname "${BASH_SOURCE[0]}")/check-command-shell-syntax.ts" "$@"
