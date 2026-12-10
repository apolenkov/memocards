#!/usr/bin/env bash
# Runs the waits and the summary of roles/monitoring and the whole playbooks/diagnostics.yml with ansible-core on
# localhost against a fake docker, and checks what they report.
#
# Both files ran command tasks with shell syntax ("$(...)", "||", "|", "2>&1"). ansible.builtin.command starts no shell,
# so docker received the syntax as arguments, and failed_when: false hid the failures: the waits of the monitoring role
# never saw a state and the diagnostics showed no logs, no environment and "No" for a listening port. This script runs
# the real tasks, so it fails when a task hands shell syntax to a program. docker, df, netstat and ss are fakes (see
# lib-fake-docker.sh): the fake docker takes exactly the arguments the tasks should send. No host, no real docker.
#
# Usage: scripts/check-monitoring-diagnostics.sh
# Needs: ansible-core (found on PATH, or run through uvx or pipx).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# shellcheck source=scripts/lib-ansible.sh
. "$ROOT/scripts/lib-ansible.sh"
# shellcheck source=scripts/lib-fake-docker.sh
. "$ROOT/scripts/lib-fake-docker.sh"
find_ansible check-monitoring-diagnostics

WORK="$(mktemp -d)"
cleanup() {
	if [ -n "$WORK" ]; then rm -rf -- "$WORK"; fi
}
trap cleanup EXIT

# A copy of what the plays need and a local inventory. The example values arrive as extra vars, as they do from
# scripts/ansible-playbook.sh with the real age file.
ANS="$WORK/repo/infrastructure/ansible"
mkdir -p "$ANS/roles"
cp -R "$ROOT/infrastructure/ansible/playbooks" "$ROOT/infrastructure/ansible/tasks" "$ROOT/infrastructure/ansible/inventory" "$ANS/"
cp -R "$ROOT/infrastructure/ansible/roles/monitoring" "$ANS/roles/monitoring"
cp "$ROOT/infrastructure/ansible/secrets.yml.example" "$ANS/secrets.yml"
printf '[vps]\nlocalhost ansible_connection=local ansible_python_interpreter=auto_silent\n' >"$ANS/inventory/flow-hosts.ini"
cat >"$ANS/playbooks/monitoring-flow.yml" <<'YML'
---
- name: The monitoring role, as setup.yml runs it
  hosts: vps
  become: false
  gather_facts: false
  roles:
    - monitoring
YML
cat >"$ANS/playbooks/gate.yml" <<'YML'
---
- name: Gate, docker is the fake one
  hosts: vps
  become: true
  gather_facts: false
  tasks:
    - name: Ask which docker runs
      ansible.builtin.command: docker --version
      register: gate
      changed_when: false
      failed_when: gate.stdout != "FAKE-DOCKER"
YML

make_fake_docker "$WORK"
export FAKE_DIR="$WORK/state"
export ANSIBLE_HOME="$WORK/.ansible" ANSIBLE_NOCOLOR=1 ANSIBLE_LOCALHOST_WARNING=False ANSIBLE_INVENTORY_UNPARSED_WARNING=False
export ANSIBLE_RETRY_FILES_ENABLED=False ANSIBLE_CONFIG="$WORK/ansible.cfg" ANSIBLE_ROLES_PATH="$ANS/roles"
printf '[defaults]\n' >"$WORK/ansible.cfg"

DEPLOY="$WORK/opt/memocards"
PORT="$(python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
failures=0
OUT=""
RC=0

# Safety: the plays run docker tasks. Before they do, the same play settings (become on, off by the extra variable, the
# same PATH) must lead to the fake docker.
mkdir -p "$FAKE_DIR"
if ! (cd "$ANS/playbooks" && PATH="$WORK/bin:$PATH" "${ANSIBLE_PLAYBOOK[@]}" -i ../inventory/flow-hosts.ini gate.yml -e ansible_become=false >"$WORK/gate.out" 2>&1); then
	echo "check-monitoring-diagnostics: the gate failed, the fake docker is not the one that runs; nothing was run" >&2
	tail -15 "$WORK/gate.out" >&2
	exit 2
fi

# play PLAYBOOK [ansible-playbook options]: runs a playbook of the copy against the fake docker; OUT is its output on one line.
play() {
	local playbook="$1"
	shift
	OUT="$(cd "$ANS/playbooks" && PATH="$WORK/bin:$PATH" "${ANSIBLE_PLAYBOOK[@]}" -i ../inventory/flow-hosts.ini "$playbook" \
		-e "@$ANS/secrets.yml" -e ansible_become=false -e ansible_host=localhost -e domain=example.test -e "app_deploy_path=$DEPLOY" -e "app_port=$PORT" \
		-e wait_retries=1 -e wait_delay=0 "$@" 2>&1)" && RC=0 || RC=$?
	printf '%s\n' "$OUT" >"$WORK/last-run.log"
	OUT="$(printf '%s' "$OUT" | sed 's/\\n/ /g' | tr -s ' \n' ' ')"
}
fresh() {
	rm -rf -- "$DEPLOY" "$FAKE_DIR"
	mkdir -p "$DEPLOY" "$FAKE_DIR"
}

ok() { printf 'ok    %s\n' "$1"; }
bad() {
	printf 'FAIL  %s\n' "$1"
	failures=$((failures + 1))
}
expect_rc() { if { [ "$2" = 0 ] && [ "$RC" -eq 0 ]; } || { [ "$2" != 0 ] && [ "$RC" -ne 0 ]; }; then ok "$1"; else
	bad "$1 (play rc $RC, wanted $2)"
	tail -25 "$WORK/last-run.log" >&2
fi; }
expect_text() { if grep -qF -- "$2" <<<"$OUT"; then ok "$1"; else bad "$1 (no \"$2\" in the output)"; fi; }
expect_no_text() { if grep -qF -- "$2" <<<"$OUT"; then bad "$1 (found \"$2\")"; else ok "$1"; fi; }
expect_log() { if grep -qF -- "$2" "$FAKE_DIR/$3" 2>/dev/null; then ok "$1"; else bad "$1 (no \"$2\" in $3)"; fi; }
expect_count() { # $1 name, $2 pattern, $3 file in FAKE_DIR, $4 expected number of matching lines
	local n=0
	if [ -f "$FAKE_DIR/$3" ]; then n="$(grep -c -- "$2" "$FAKE_DIR/$3" || true)"; fi
	if [ "$n" = "$4" ]; then ok "$1"; else bad "$1 ($n lines match \"$2\" in $3, expected $4)"; fi
}

# The waits of the role and the summary. The role runs with the tags of its verification part: the route check is skipped
# (it asks a Traefik on port 8080), and so are the config and deploy tasks.
monitoring() { play monitoring-flow.yml --tags monitoring --skip-tags config,deploy,routes; }

echo "--- monitoring 1: all three containers are up"
fresh
printf 'healthy\n' >"$FAKE_DIR/seq.health.memocards-docker-socket-proxy"
printf 'healthy\n' >"$FAKE_DIR/seq.health.memocards-grafana-prod"
printf 'running\n' >"$FAKE_DIR/seq.status.memocards-traefik"
monitoring
expect_rc "the play succeeds" 0
expect_log "the socket proxy is asked by its healthcheck state" "inspect health memocards-docker-socket-proxy" calls.log
expect_log "Grafana is asked by its healthcheck state" "inspect health memocards-grafana-prod" calls.log
expect_log "Traefik has no healthcheck, it is asked by its status" "inspect status memocards-traefik" calls.log
expect_text "the summary shows the Traefik state" "Traefik: running"
expect_text "the summary shows the socket proxy state" "Docker Socket Proxy: healthy (security layer)"
expect_text "the summary shows the Grafana state" "Grafana: localhost:3000 (healthy)"

echo "--- monitoring 2: the containers are not in the expected state"
fresh
printf 'unhealthy\n' >"$FAKE_DIR/seq.health.memocards-docker-socket-proxy"
printf 'starting\n' >"$FAKE_DIR/seq.health.memocards-grafana-prod"
printf 'restarting\n' >"$FAKE_DIR/seq.status.memocards-traefik"
monitoring
expect_rc "the play still succeeds (the waits only inform)" 0
expect_count "the socket proxy is asked twice (one retry)" 'inspect health memocards-docker-socket-proxy' calls.log 2
expect_count "Grafana is asked twice (one retry)" 'inspect health memocards-grafana-prod' calls.log 2
expect_count "Traefik is asked twice (one retry)" 'inspect status memocards-traefik' calls.log 2
expect_text "the summary shows the Traefik state" "Traefik: restarting"
expect_text "the summary shows the socket proxy state" "Docker Socket Proxy: unhealthy (security layer)"
expect_text "the summary shows the Grafana state" "Grafana: localhost:3000 (starting)"

echo "--- monitoring 3: the containers do not exist"
fresh
monitoring
expect_rc "the play still succeeds" 0
expect_text "the summary says the Traefik state is unavailable" "Traefik: unavailable"
expect_text "the summary says the Grafana state is unavailable" "Grafana: localhost:3000 (unavailable)"

echo "--- monitoring 4: the quick tag skips the waits"
fresh
play monitoring-flow.yml --tags monitoring,quick --skip-tags config,deploy,routes
expect_rc "the play succeeds" 0
expect_count "no container is asked" '^inspect ' calls.log 0
expect_text "the summary says nothing was checked" "Traefik: not checked"

# Diagnostics: the whole playbook. The fake docker has no ps and no stats, so those tasks end with an error that the play
# tolerates (failed_when: false), as it does on a host where the container is missing.
echo "--- diagnostics 1: the application runs and listens"
fresh
printf 'FAKE-APP-LOG-1\nFAKE-APP-LOG-2\n' >"$FAKE_DIR/logs.memocards-app-prod"
printf 'SERVER_PORT=8080\nHOME=/root\nDB_HOST=db.test\nPATH=/usr/bin\nAPP_MODE=prod\nDB_PASSWORD=probe-secret-123\nDB_PASSWD=probe-passwd-012\nAPP_CREDENTIALS=probe-cred-345\nAPP_API_KEY=probe-key-456\nMANAGEMENT_TOKEN=probe-token-789\nJAVA_OPTS=-Dname=APP_NAME\n' >"$FAKE_DIR/env.memocards-app-prod"
printf 'LISTEN 0 4096 *:%s users:(("java",pid=1,fd=9))\n' "$PORT" >"$FAKE_DIR/listen"
play diagnostics.yml
expect_rc "the play succeeds" 0
expect_log "the logs are asked with docker's own arguments" "logs --tail 100 memocards-app-prod" calls.log
expect_text "the first log line is shown" "FAKE-APP-LOG-1"
expect_text "the second log line is shown" "FAKE-APP-LOG-2"
expect_text "the environment is filtered and sorted, secrets are masked" "APP_API_KEY=******** APP_CREDENTIALS=******** APP_MODE=prod DB_HOST=db.test DB_PASSWD=******** DB_PASSWORD=******** MANAGEMENT_TOKEN=******** SERVER_PORT=8080"
expect_no_text "the database password is not shown" "probe-secret-123"
expect_no_text "an API key is not shown" "probe-key-456"
expect_no_text "a short password name is not shown" "probe-passwd-012"
expect_no_text "a credentials variable is not shown" "probe-cred-345"
expect_no_text "a token is not shown" "probe-token-789"
expect_no_text "other variables are not shown" "HOME=/root"
expect_no_text "a variable whose value holds a prefix is not shown" "JAVA_OPTS"
expect_text "the listening port is shown" "LISTEN 0 4096 *:$PORT"
expect_text "the summary says the port is listening" "Port Listening: Yes"
expect_log "sh -c gets its script as one argument" "exec memocards-app-prod sh -c nc -zv postgres 5432 2>&1 || echo 'Database connection failed' [argc=5]" calls.log
expect_text "the database check output is shown" "fake sh -c output"

echo "--- diagnostics 2: no container, nothing listens"
fresh
play diagnostics.yml
expect_rc "the play succeeds" 0
expect_text "the log fallback is shown" "Could not retrieve logs"
expect_text "the environment fallback is shown" "Could not retrieve environment"
expect_text "the port fallback is shown" "Port $PORT not listening"
expect_text "the summary says the port is not listening" "Port Listening: No"

if [ "$failures" -ne 0 ]; then
	echo "check-monitoring-diagnostics: $failures check(s) failed" >&2
	exit 1
fi
echo "check-monitoring-diagnostics: all checks passed"
