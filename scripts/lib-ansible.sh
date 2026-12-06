# shellcheck shell=bash
# Sourced by the check scripts. Sets ANSIBLE to the command that runs ansible-core: ansible from PATH, else uvx, else pipx.
# $1 is the name of the calling script, used in messages.
find_ansible() {
  if command -v ansible >/dev/null 2>&1; then
    ANSIBLE=(ansible)
  elif command -v uvx >/dev/null 2>&1; then
    ANSIBLE=(uvx --from "ansible-core>=2.15" ansible)
  elif command -v pipx >/dev/null 2>&1; then
    ANSIBLE=(pipx run --spec "ansible-core>=2.15" ansible)
  else
    echo "$1: ansible, uvx or pipx is required" >&2
    exit 2
  fi
  echo "$1: ansible command: ${ANSIBLE[*]}"
}
