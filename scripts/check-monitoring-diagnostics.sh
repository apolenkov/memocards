#!/usr/bin/env bash
# Runs the waits and the summary of roles/monitoring and the whole playbooks/diagnostics.yml with ansible-core on
# localhost against a fake docker, and checks what they report. The logic and its description are in
# check-monitoring-diagnostics.ts, run by Node.js (version in .nvmrc).
#
# Usage: scripts/check-monitoring-diagnostics.sh
# Needs: Node.js and ansible-core (found on PATH, or run through uvx or pipx).
exec node "$(dirname "${BASH_SOURCE[0]}")/check-monitoring-diagnostics.ts" "$@"
