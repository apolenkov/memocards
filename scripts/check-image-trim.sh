#!/usr/bin/env bash
# Checks which local images deploy.yml and the app role remove after a deploy: the variable images_to_remove for
# sample outputs of docker images, and the shared tasks against a fake docker. The logic and its description are in
# check-image-trim.ts, run by Node.js (version in .nvmrc).
#
# Usage: scripts/check-image-trim.sh
# Needs: Node.js and ansible (found on PATH, or run through uvx or pipx).
exec node "$(dirname "${BASH_SOURCE[0]}")/check-image-trim.ts" "$@"
