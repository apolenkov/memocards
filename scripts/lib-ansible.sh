# shellcheck shell=bash
# Sourced by the check scripts. Sets ANSIBLE and ANSIBLE_PLAYBOOK to the commands that run ansible-core and
# ansible-playbook: from PATH, else uvx, else pipx. $1 is the name of the calling script, used in messages.
find_ansible() {
  # ANSIBLE and ANSIBLE_PLAYBOOK are read by the scripts that source this file.
  # shellcheck disable=SC2034
  if command -v ansible >/dev/null 2>&1; then
    ANSIBLE=(ansible)
    ANSIBLE_PLAYBOOK=(ansible-playbook)
  elif command -v uvx >/dev/null 2>&1; then
    ANSIBLE=(uvx --from "ansible-core>=2.15" ansible)
    ANSIBLE_PLAYBOOK=(uvx --from "ansible-core>=2.15" ansible-playbook)
  elif command -v pipx >/dev/null 2>&1; then
    ANSIBLE=(pipx run --spec "ansible-core>=2.15" ansible)
    ANSIBLE_PLAYBOOK=(pipx run --spec "ansible-core>=2.15" ansible-playbook)
  else
    echo "$1: ansible, uvx or pipx is required" >&2
    exit 2
  fi
  echo "$1: ansible command: ${ANSIBLE[*]}"
}
