#!/usr/bin/env bash
# Checks that the image tag reaches docker compose: renders env.prod.j2 with Ansible on localhost and lets docker
# compose resolve the real compose files. The logic and its description are in check-image-tag.ts, run by Node.js
# (version in .nvmrc).
#
# Usage: scripts/check-image-tag.sh
# Needs: Node.js, docker compose, and ansible (found on PATH, or run through uvx or pipx).
exec node "$(dirname "${BASH_SOURCE[0]}")/check-image-tag.ts" "$@"
