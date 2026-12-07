#!/usr/bin/env bash
# Checks that make jib-push publishes only from a working tree without changes to tracked files.
#
# The image version comes from git describe --dirty. A tracked file changed before the publish, for example by an
# earlier build, would tag the image "<version>-dirty", and a deploy by the version tag would not find it.
# The Makefile is copied into a temporary repository and Gradle is replaced by a stub, so nothing is built or pushed.
#
# Usage: scripts/check-jib-push.sh
# Needs: git and make.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="$(mktemp -d)"
trap '[ -n "$WORK" ] && rm -rf -- "$WORK"' EXIT

cp "$ROOT/Makefile" "$WORK/Makefile"
printf '#!/bin/sh\necho "$@" >>gradle-calls\n' >"$WORK/gradle-stub"
chmod +x "$WORK/gradle-stub"
echo "committed" >"$WORK/tracked"
git -C "$WORK" init -q
git -C "$WORK" add Makefile gradle-stub tracked
git -C "$WORK" -c user.name=check -c user.email=check@example.com -c commit.gpgsign=false commit -qm init

failures=0
check() { # $1 name, $2 expected: publishes or refuses
  rm -f -- "$WORK/gradle-calls"
  local rc=0 actual=refuses
  make -C "$WORK" jib-push GRADLE=./gradle-stub >"$WORK/make.log" 2>&1 || rc=$?
  if [ -f "$WORK/gradle-calls" ]; then actual=publishes; fi
  local passed=false
  case "$actual:$2" in
    publishes:publishes) if [ "$rc" -eq 0 ]; then passed=true; fi ;;
    refuses:refuses) if [ "$rc" -ne 0 ]; then passed=true; fi ;;
  esac
  if "$passed"; then
    printf 'ok    %-40s %s\n' "$1" "$actual"
  else
    printf 'FAIL  %-40s expected %s, got %s (make rc %s)\n' "$1" "$2" "$actual" "$rc"
    failures=$((failures + 1))
  fi
}

check "clean tree" publishes
echo "untracked" >"$WORK/untracked"
check "an untracked file only" publishes
echo "changed" >"$WORK/tracked"
check "a changed tracked file" refuses
git -C "$WORK" add tracked
check "a staged change" refuses

if [ "$failures" -ne 0 ]; then
  echo "check-jib-push: $failures check(s) failed" >&2
  exit 1
fi
echo "check-jib-push: all checks passed"
