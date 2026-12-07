#!/usr/bin/env bash
# Finds Ansible tasks whose shell text does not match the module that runs it.
#
# 1. A command task with shell syntax: $(...), ||, &&, |, ;, > or 2>.
#    ansible.builtin.command does not start a shell. It hands such text to the program as arguments, so
#      docker inspect --format=... name 2>/dev/null || echo "missing"
#    makes docker inspect the names "2>/dev/null", "||", "echo" and "missing" as well and exits with 1, and a task with
#    failed_when: false hides it. The health waits of deploy.yml and of the monitoring role, and three diagnostics tasks,
#    were broken this way. Use ansible.builtin.shell when a task needs a shell, or write the command without it.
#    A command that starts a shell itself is fine: in `docker exec NAME sh -c "a || b"` the quoted text is one argument of
#    sh. The quoted text after `sh -c` or `bash -c` is not read; the same operators outside the quotes are reported.
#    Text inside {{ }} and {% %} is not read either.
#    It is a net for the usual slips, not a parser. `||`, `&&`, `2>`, `>&` and `$(` are found anywhere in the line; a
#    single `|`, `>` or `>>` only with a space on both sides, and `;` only before a space or the end of the line. Text such as
#    `docker ps >/tmp/x`, `a;b`, `a|b`, a backtick, `<` or a single `&` is not found.
# 2. A shell task that uses bash syntax (pipefail, {1..30}, [[ ]], <( )) without `executable: /bin/bash`. Without it
#    Ansible runs /bin/sh, which is dash on Debian and Ubuntu: `set -o pipefail` stops the task and `{1..30}` is not expanded.
#
# Usage: scripts/check-command-shell-syntax.sh [file ...]
# Without arguments it checks every yml file under infrastructure/ansible except templates, inventory and secrets. It
# is a text check: it does not see a task that is built from a variable.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANSIBLE_DIR="$ROOT/infrastructure/ansible"

# Prints "file:line: text" for every line of a command task that has shell syntax. The lines of a task are the module
# line and the deeper lines under it.
scan_command() {
  awk '
    function indent(s) { match(s, /^ */); return RLENGTH }
    BEGIN {
      sq = sprintf("%c", 39)
      quoted = "(ba)?sh -c (\"[^\"]*\"|" sq "[^" sq "]*" sq ")"
    }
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
        gsub(/\{\{[^}]*\}\}/, "J", text)
        gsub(/\{%[^%]*%\}/, "", text)
        gsub(quoted, "sh -c Q", text)
        if (text !~ /^#/ && text ~ /(\|\||&&|2>|>&|\$\(|[ ]\|[ ]|[ ]>>?[ ]|;([ ]|$))/) print FILENAME ":" FNR ": " line
      }
    }' "$@"
}

# Prints "file:line: text" for the first line with bash syntax of every shell task that has no executable.
scan_bashisms() {
  awk '
    function flush() {
      if (is_shell && bad != "" && !has_exec) print bad_file ":" bad_line ": " bad
      is_shell = 0; has_exec = 0; bad = ""; bad_line = 0
    }
    FNR == 1 { flush() }
    {
      line = $0
      if (line ~ /^[ ]*- (name|ansible\.builtin\.[a-z_]+):/) flush()
      if (line ~ /^[ ]*(-[ ]+)?(ansible\.builtin\.)?shell:/) is_shell = 1
      if (line ~ /^[ ]*executable:[ ]*(\/usr)?\/bin\/bash[ ]*$/) has_exec = 1
      text = line
      sub(/^[ ]*/, "", text)
      gsub(/\{\{[^}]*\}\}/, "J", text)
      if (bad == "" && text !~ /^#/ && text ~ /(pipefail|\{[0-9]+\.\.[0-9]+\}|\[\[|<\()/) {
        bad = text; bad_line = FNR; bad_file = FILENAME
      }
    }
    END { flush() }' "$@"
}

# The check must see what it is meant to see: samples with shell syntax in a command task, and with bash syntax in a shell
# task without an executable, are found, and the same text in a task that is right is not.
SAMPLE="$(mktemp)"
trap '[ -n "$SAMPLE" ] && rm -f -- "$SAMPLE"' EXIT
cat >"$SAMPLE" <<'YML'
- name: bad, command with a shell fallback
  ansible.builtin.command:
    cmd: docker inspect --format x name 2>/dev/null || echo "missing"
  register: a
- name: bad, inline value
  ansible.builtin.command: echo $(date)
- name: bad, the operators are outside the quotes of sh -c
  ansible.builtin.command:
    cmd: docker exec name sh -c "nc -zv db 5432" 2>&1 || echo "failed"
- name: bad, a pipe
  ansible.builtin.command: docker exec name env | grep DB_
- name: bad, a redirect
  ansible.builtin.command: docker ps > /tmp/ps.txt
- name: bad, two commands
  ansible.builtin.command: docker ps; echo done
- name: fine, shell module
  ansible.builtin.shell: docker inspect name 2>/dev/null || echo "missing"
  args:
    executable: /bin/bash
- name: fine, the shell is started by the command itself
  ansible.builtin.command:
    cmd: docker exec name sh -c "nc -zv db 5432 2>&1 || echo 'failed'"
- name: fine, a filter and a pipe inside a format argument
  ansible.builtin.command:
    cmd: docker exec {{ name | quote }} images --format {% raw %}{{.CreatedAt}}|{{.ID}}{% endraw %}
  register: b
  failed_when: b.rc != 0 and b.rc != 1
YML
found="$(scan_command "$SAMPLE" | wc -l | tr -d ' ')"
if [ "$found" != "6" ]; then
  echo "check-command-shell-syntax: the self-test found $found line(s) of shell syntax in the command samples, expected 6" >&2
  exit 1
fi
cat >"$SAMPLE" <<'YML'
- name: bad, pipefail under sh
  ansible.builtin.shell: |
    set -o pipefail
    docker ps | grep x
- name: bad, brace expansion under sh
  ansible.builtin.shell:
    cmd: |
      for i in {1..30}; do echo $i; done
- name: bad, an executable that is not bash
  ansible.builtin.shell:
    cmd: set -o pipefail; docker ps | grep x
    executable: /bin/sh
- name: fine, bash is named in args
  ansible.builtin.shell: |
    set -o pipefail
    docker ps | grep x
  args:
    executable: /bin/bash
- name: fine, bash is named next to cmd
  ansible.builtin.shell:
    cmd: for i in {1..30}; do echo $i; done
    executable: /bin/bash
- name: fine, plain shell text
  ansible.builtin.shell: docker ps | grep x
YML
found="$(scan_bashisms "$SAMPLE" | wc -l | tr -d ' ')"
if [ "$found" != "3" ]; then
  echo "check-command-shell-syntax: the self-test found $found line(s) of bash syntax in the shell samples, expected 3" >&2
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

status=0
hits="$(scan_command "${files[@]}")"
if [ -n "$hits" ]; then
  printf '%s\n' "$hits" >&2
  echo "check-command-shell-syntax: shell syntax in a command task (see the lines above): use ansible.builtin.shell or drop the syntax" >&2
  status=1
fi
hits="$(scan_bashisms "${files[@]}")"
if [ -n "$hits" ]; then
  printf '%s\n' "$hits" >&2
  echo "check-command-shell-syntax: bash syntax in a shell task without executable (see the lines above): add executable: /bin/bash" >&2
  status=1
fi
if [ "$status" -ne 0 ]; then exit 1; fi
echo "check-command-shell-syntax: no shell syntax in the command tasks and no unmarked bash syntax in the shell tasks of ${#files[@]} file(s)"
