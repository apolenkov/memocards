#!/usr/bin/env bash
# Runs the whole playbooks/deploy.yml with ansible-core on localhost against a fake docker, and checks how its parts
# fit. The logic and its description are in check-deploy-flow.ts, run by Node.js (version in .nvmrc).
#
# Usage: scripts/check-deploy-flow.sh
# Needs: Node.js, ansible-core (found on PATH, or run through uvx or pipx) and python3.
exec node "$(dirname "${BASH_SOURCE[0]}")/check-deploy-flow.ts" "$@"
