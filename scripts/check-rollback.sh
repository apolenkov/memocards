#!/usr/bin/env bash
# Checks the rollback of deploy.yml (infrastructure/ansible/tasks/rollback.yml) against a fake docker and a local HTTP
# server. The logic and its description are in check-rollback.ts, run by Node.js (version in .nvmrc).
#
# ROLLBACK_TASKS=file runs another tasks file against the same cases, to see the checks fail on the old logic.
# Usage: scripts/check-rollback.sh
# Needs: Node.js, ansible-core (found on PATH, or run through uvx or pipx) and python3. No docker, no host.
exec node "$(dirname "${BASH_SOURCE[0]}")/check-rollback.ts" "$@"
