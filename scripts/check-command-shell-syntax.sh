#!/usr/bin/env bash
# Finds command tasks that carry shell syntax: $(...), ||, &&, 2> or >&.
#
# ansible.builtin.command does not start a shell. It hands such text to the program as arguments, so
#   docker inspect --format=... name 2>/dev/null || echo "missing"
# makes docker inspect the names "2>/dev/null", "||", "echo" and "missing" as well and exits with 1, and a task with
# failed_when: false hides it. The health waits of deploy.yml and of the monitoring role, and three diagnostics tasks, were
# broken this way. Use ansible.builtin.shell when a task needs a shell, or write the command without it.
# A command that starts a shell itself is fine: in `docker exec NAME sh -c "a || b"` the quoted text is one argument
# of sh. A line with `sh -c` or `bash -c` is not reported.
#
# Usage: scripts/check-command-shell-syntax.sh [file ...]
# Without arguments it checks every yml file under infrastructure/ansible except templates, inventory and secrets. It
# is a text check: it does not see a command task that is built from a variable.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANSIBLE_DIR="$ROOT/infrastructure/ansible"

# Prints "file:line: text" for every line of a command task that has shell syntax. The lines of a task are the module
# line and the deeper lines under it.
scan() {
  awk '
    function indent(s) { match(s, /^ */); return RLENGTH }
    FNR == 1 { in_cmd = 0 }
    {
      line = $0
      if (in_cmd && line !~ /^[ ]*$/ && indent(line) <= cmd_indent) in_cmd = 0
      if (!in_cmd && line ~ /^[ ]*(-[ ]+)?(ansible\.builtin\.)?command:/) {
        in_cmd = 1
        cmd_indent = indent(line)
        if (line ~ /^[ ]*-[ ]/) cmd_indent += 2
      }
      if (in_cmd) {
        text = line
        sub(/^[ ]*/, "", text)
        if (text !~ /^#/ && text !~ /(^|[ ])(ba)?sh -c / && text ~ /(\|\||&&|2>|>&|\$\()/) print FILENAME ":" FNR ": " line
      }
    }' "$@"
}

# The check must see what it is meant to see: a sample with shell syntax in a command task is found, and the same
# text in a shell task, or a command task without it, is not.
SAMPLE="$(mktemp)"
trap '[ -n "$SAMPLE" ] && rm -f -- "$SAMPLE"' EXIT
cat >"$SAMPLE" <<'YML'
- name: bad, command with a shell fallback
  ansible.builtin.command:
    cmd: docker inspect --format x name 2>/dev/null || echo "missing"
  register: a
- name: bad, inline value
  ansible.builtin.command: echo $(date)
- name: fine, shell module
  ansible.builtin.shell: docker inspect name 2>/dev/null || echo "missing"
- name: fine, the shell is started by the command itself
  ansible.builtin.command:
    cmd: docker exec name sh -c "nc -zv db 5432 2>&1 || echo 'failed'"
- name: fine, a pipe inside a format argument
  ansible.builtin.command:
    cmd: docker images --format {% raw %}{{.CreatedAt}}|{{.ID}}{% endraw %}
  register: b
  failed_when: b.rc != 0 and b.rc != 1
YML
found="$(scan "$SAMPLE" | wc -l | tr -d ' ')"
if [ "$found" != "2" ]; then
  echo "check-command-shell-syntax: the self-test found $found line(s) in the sample, expected 2" >&2
  exit 1
fi

if [ "$#" -gt 0 ]; then
  files=("$@")
else
  files=()
  while IFS= read -r f; do files+=("$f"); done < <(
    find "$ANSIBLE_DIR" -name '*.yml' -not -path '*/templates/*' -not -path '*/inventory/*' -not -name 'secrets*.yml' | sort
  )
fi

hits="$(scan "${files[@]}")"
if [ -n "$hits" ]; then
  printf '%s\n' "$hits" >&2
  echo "check-command-shell-syntax: shell syntax in a command task (see the lines above): use ansible.builtin.shell or drop the syntax" >&2
  exit 1
fi
echo "check-command-shell-syntax: no shell syntax in the command tasks of ${#files[@]} file(s)"
