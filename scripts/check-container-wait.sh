#!/usr/bin/env bash
# Checks infrastructure/ansible/tasks/wait-container.yml, the wait that deploy.yml shares, by running it with
# ansible-core on localhost against a fake docker. The logic and its description are in check-container-wait.ts,
# run by Node.js (version in .nvmrc).
#
# Usage: scripts/check-container-wait.sh
# Needs: Node.js and ansible-core (found on PATH, or run through uvx or pipx). No docker, no host, no network.
exec node "$(dirname "${BASH_SOURCE[0]}")/check-container-wait.ts" "$@"
