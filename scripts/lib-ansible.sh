# shellcheck shell=bash
# Sourced by the check scripts. Sets ANSIBLE and ANSIBLE_PLAYBOOK to the commands that run ansible-core and
# ansible-playbook: from PATH, else uvx, else pipx. $1 is the name of the calling script, used in messages.
#
# ANSIBLE_CORE_SPEC (for example "ansible-core==2.16.*") runs a chosen version through uvx or pipx even when ansible is
# on PATH. The default is ansible-core>=2.15, the floor of infrastructure/ansible/requirements.txt. With uvx, UV_PYTHON
# picks the interpreter, for a version that does not run on the newest Python.
find_ansible() {
  local spec="${ANSIBLE_CORE_SPEC:-ansible-core>=2.15}"
  # ANSIBLE and ANSIBLE_PLAYBOOK are read by the scripts that source this file.
  # shellcheck disable=SC2034
  if [ -z "${ANSIBLE_CORE_SPEC:-}" ] && command -v ansible >/dev/null 2>&1; then
    ANSIBLE=(ansible)
    ANSIBLE_PLAYBOOK=(ansible-playbook)
  elif command -v uvx >/dev/null 2>&1; then
    ANSIBLE=(uvx --from "$spec" ansible)
    ANSIBLE_PLAYBOOK=(uvx --from "$spec" ansible-playbook)
  elif command -v pipx >/dev/null 2>&1; then
    ANSIBLE=(pipx run --spec "$spec" ansible)
    ANSIBLE_PLAYBOOK=(pipx run --spec "$spec" ansible-playbook)
  else
    echo "$1: ansible, uvx or pipx is required" >&2
    exit 2
  fi
  local version
  version="$("${ANSIBLE[@]}" --version 2>/dev/null | head -1 || true)"
  echo "$1: ansible command: ${ANSIBLE[*]} (${version:-version unknown})"
}
