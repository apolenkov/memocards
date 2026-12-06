#!/usr/bin/env bash
# Checks infrastructure/ansible/tasks/wait_container.yml, the wait that deploy.yml and the roles share.
#
# The waits used to be `command` tasks with shell syntax (`$(...)`, `||`, `2>/dev/null`). The command module passes
# that to docker as arguments, so the old waits got rc 2 or rc 1 with an empty or accidental output, and
# failed_when: false hid it. This script runs the real tasks file with ansible-core on localhost against a fake docker
# that accepts only the exact arguments `inspect --format <format> <name>`, as the real one would, and checks: the wait
# ends at the first expected state, it retries while the state is not expected (retries + 1 calls in all), it fails when
# the state never is, and it only records the result when wait_required is false.
#
# Usage: scripts/check-container-wait.sh
# Needs: ansible-core (found on PATH, or run through uvx or pipx). No docker, no host, no network.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TASKS="$ROOT/infrastructure/ansible/tasks/wait_container.yml"

# shellcheck source=scripts/lib-ansible.sh
. "$ROOT/scripts/lib-ansible.sh"
find_ansible check-container-wait

WORK="$(mktemp -d)"
trap '[ -n "$WORK" ] && rm -rf -- "$WORK"' EXIT
mkdir -p "$WORK/bin" "$WORK/state"
export ANSIBLE_HOME="$WORK/.ansible" ANSIBLE_NOCOLOR=1 ANSIBLE_LOCALHOST_WARNING=False ANSIBLE_INVENTORY_UNPARSED_WARNING=False
export ANSIBLE_RETRY_FILES_ENABLED=False ANSIBLE_CONFIG="$WORK/ansible.cfg"
printf '[defaults]\n' >"$WORK/ansible.cfg"

# The fake docker: the answer of call N is line N of $FAKE_DIR/seq (the last line repeats), ERROR means rc 1.
cat >"$WORK/bin/docker" <<'FAKE'
#!/usr/bin/env bash
case "${1:-}" in
  --version) echo "FAKE-DOCKER"; exit 0 ;;
  inspect)
    if [ "$#" -ne 4 ] || [ "$2" != "--format" ] || [ "$3" != "$FAKE_FORMAT" ] || [ "$4" != "$FAKE_NAME" ]; then
      echo "error: no such object: $*" >&2
      exit 1
    fi
    echo "$*" >>"$FAKE_DIR/calls"
    n="$(wc -l <"$FAKE_DIR/calls" | tr -d ' ')"
    line="$(sed -n "${n}p" "$FAKE_DIR/seq")"
    [ -n "$line" ] || line="$(tail -n 1 "$FAKE_DIR/seq")"
    if [ "$line" = "ERROR" ]; then echo "error: no such object: $4" >&2; exit 1; fi
    echo "$line"
    ;;
  *) echo "fake docker: unsupported command: $*" >&2; exit 125 ;;
esac
FAKE
chmod +x "$WORK/bin/docker"

cat >"$WORK/test.yml" <<YML
---
- name: wait_container.yml against a fake docker
  hosts: localhost
  connection: local
  gather_facts: false
  tasks:
    # Safety: the real docker must never be reached from here.
    - name: Gate, docker is the fake one
      ansible.builtin.command: docker --version
      register: gate
      changed_when: false
      failed_when: gate.stdout != "FAKE-DOCKER"

    - name: The wait under test
      ansible.builtin.import_tasks: $TASKS

    - name: Result
      ansible.builtin.debug:
        msg: "RESULT state={{ wait_container_state }} ok={{ wait_container_ok }}"
YML

failures=0

# $1 name, $2 answers of docker (separated by spaces), $3 expected rc of the play (0 or fail),
# $4 text that the output must contain, $5 expected number of docker calls, $6 extra variables as JSON
check_wait() {
  local name="$1" answers="$2" want="$3" text="$4" calls="$5" extra="$6" rc=0 got format out
  : >"$WORK/state/calls"
  printf '%s\n' "${answers// /$'\n'}" >"$WORK/state/seq"
  format='{{.State.Health.Status}}'
  case "$extra" in *'"wait_field": "status"'*) format='{{.State.Status}}' ;; esac
  out="$(cd "$WORK" && PATH="$WORK/bin:$PATH" FAKE_DIR="$WORK/state" FAKE_NAME=memocards-test FAKE_FORMAT="$format" \
    "${ANSIBLE_PLAYBOOK[@]}" test.yml -e "$extra" -e wait_container=memocards-test -e wait_delay=0 2>&1)" || rc=$?
  got="$(wc -l <"$WORK/state/calls" | tr -d ' ')"
  if { [ "$want" = "0" ] && [ "$rc" -eq 0 ]; } || { [ "$want" != "0" ] && [ "$rc" -ne 0 ]; }; then
    if grep -qF -- "$text" <<<"$(printf '%s' "$out" | tr -s ' \n' ' ')" && [ "$got" = "$calls" ]; then
      printf 'ok    %-52s docker calls: %s\n' "$name" "$got"
    else
      printf 'FAIL  %-52s want text "%s" and %s calls, got %s calls\n' "$name" "$text" "$calls" "$got"
      printf '%s\n' "$out" | tail -12 >&2
      failures=$((failures + 1))
    fi
  else
    printf 'FAIL  %-52s play rc %s, wanted %s\n' "$name" "$rc" "$want"
    printf '%s\n' "$out" | tail -12 >&2
    failures=$((failures + 1))
  fi
}


check_wait "healthy at once"                        "healthy"                      0    "state=healthy ok=True" 1 '{"wait_retries": 5}'
check_wait "starting, starting, healthy"            "starting starting healthy"    0    "state=healthy ok=True" 3 '{"wait_retries": 5}'
check_wait "unhealthy to the end, required"         "unhealthy"                    fail "is unhealthy after 3 retries" 4 '{"wait_retries": 3}'
check_wait "unhealthy to the end, only recorded"    "unhealthy"                    0    "state=unhealthy ok=False" 4 '{"wait_retries": 3, "wait_required": false}'
check_wait "container missing, required"            "ERROR"                        fail "is unavailable after 2 retries" 3 '{"wait_retries": 2}'
check_wait "container missing, only recorded"       "ERROR"                        0    "state=unavailable ok=False" 3 '{"wait_retries": 2, "wait_required": false}'
check_wait "status running at once"                 "running"                      0    "state=running ok=True" 1 '{"wait_field": "status", "wait_ok_states": ["running"], "wait_retries": 4}'
check_wait "status restarting to the end, recorded" "restarting"                   0    "state=restarting ok=False" 3 '{"wait_field": "status", "wait_ok_states": ["running"], "wait_retries": 2, "wait_required": false}'
check_wait "two states accepted"                    "starting running"             0    "state=running ok=True" 2 '{"wait_field": "health", "wait_ok_states": ["healthy", "running"], "wait_retries": 4}'

if [ "$failures" -ne 0 ]; then
  echo "check-container-wait: $failures check(s) failed" >&2
  exit 1
fi
echo "check-container-wait: all checks passed"
