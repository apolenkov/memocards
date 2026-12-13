#!/usr/bin/env bash
# Checks that make jib-push publishes only from a working tree without changes to tracked files.
# The logic and its description are in check-jib-push.ts, run by Node.js (version in .nvmrc).
#
# Usage: scripts/check-jib-push.sh
# Needs: Node.js, git and make.
exec node "$(dirname "${BASH_SOURCE[0]}")/check-jib-push.ts" "$@"
