#!/usr/bin/env bash
# One-command local demo: PostgreSQL in Docker + the application with demo data.
# Usage: make demo   (or scripts/demo.sh). Stop: Ctrl+C, then `make demo-stop`.
# Needs Node.js (version in .nvmrc), JDK 21 and a running Docker engine. No secrets: values come from .env.example.
# The logic is in demo.ts.
exec node "$(dirname "${BASH_SOURCE[0]}")/demo.ts" "$@"
