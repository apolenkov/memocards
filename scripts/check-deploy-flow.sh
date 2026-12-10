#!/usr/bin/env bash
# Runs the whole playbooks/deploy.yml with ansible-core on localhost against a fake docker, and checks how its parts fit.
#
# The other check scripts run one tasks file each (the wait, the rollback, the image trim). This one runs the playbook
# itself, so it also covers what the files do not: the imports of the shared tasks, the variables they read, the
# summaries, the backups that the copy tasks make and the rescue block restores. A copy of the ansible directory is
# used, with the example values passed as extra vars and a local inventory, so nothing in the repository changes. docker
# and df are fakes (see lib-fake-docker.sh), community.docker.docker_image_pull is a stub, an HTTP server answers the
# health URL, become is off and app_deploy_path is a temporary folder. No host, no real docker, no ghcr.io.
#
# Usage: scripts/check-deploy-flow.sh
# Needs: ansible-core (found on PATH, or run through uvx or pipx), jq and python3.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

for tool in jq python3; do
	command -v "$tool" >/dev/null 2>&1 || {
		echo "check-deploy-flow: $tool is required" >&2; exit 2
	}
done
# shellcheck source=scripts/lib-ansible.sh
. "$ROOT/scripts/lib-ansible.sh"
# shellcheck source=scripts/lib-fake-docker.sh
. "$ROOT/scripts/lib-fake-docker.sh"
find_ansible check-deploy-flow

WORK="$(mktemp -d)"
SERVER_PID=""
cleanup() {
	if [ -n "$SERVER_PID" ]; then kill "$SERVER_PID" 2>/dev/null || true; fi
	if [ -n "$WORK" ]; then rm -rf -- "$WORK"; fi
}
trap cleanup EXIT

# A copy of the playbooks and an inventory. The playbooks no longer read a secrets file; the example values arrive as
# extra vars, as they do from scripts/ansible-playbook.sh with the real age file.
REPO="$WORK/repo"
ANS="$REPO/infrastructure/ansible"
mkdir -p "$ANS/roles/app"
cp -R "$ROOT/infrastructure/ansible/playbooks" "$ROOT/infrastructure/ansible/tasks" "$ROOT/infrastructure/ansible/inventory" "$ANS/"
cp -R "$ROOT/infrastructure/ansible/roles/app/templates" "$ANS/roles/app/templates"
cp "$ROOT/docker-compose.yml" "$REPO/docker-compose.yml"
cp "$ROOT/infrastructure/ansible/secrets.yml.example" "$ANS/secrets.yml"
printf '[vps]\nlocalhost ansible_connection=local ansible_python_interpreter=auto_silent\n' >"$ANS/inventory/flow-hosts.ini"

# The stub of the one collection module the playbook uses.
COLL="$WORK/colls/ansible_collections/community/docker"
mkdir -p "$COLL/plugins/modules"
cat >"$COLL/plugins/modules/docker_image_pull.py" <<'PY'
#!/usr/bin/python
from __future__ import annotations

DOCUMENTATION = r"""
module: docker_image_pull
short_description: stub of the pull, for tests
description: Does nothing.
options:
  name:
    type: str
    required: true
author: test
"""

from ansible.module_utils.basic import AnsibleModule


def main():
    module = AnsibleModule(argument_spec={"name": {"type": "str", "required": True}}, supports_check_mode=True)
    module.exit_json(changed=False, msg="stub pull of " + module.params["name"])


if __name__ == "__main__":
    main()
PY

make_fake_docker "$WORK"
export FAKE_DIR="$WORK/state"
export ANSIBLE_HOME="$WORK/.ansible" ANSIBLE_NOCOLOR=1 ANSIBLE_LOCALHOST_WARNING=False ANSIBLE_INVENTORY_UNPARSED_WARNING=False
export ANSIBLE_RETRY_FILES_ENABLED=False ANSIBLE_CONFIG="$WORK/ansible.cfg" ANSIBLE_COLLECTIONS_PATH="$WORK/colls"
printf '[defaults]\n' >"$WORK/ansible.cfg"

# The health URL: a local server answers 200 on one port.
PORT="$(python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')"
mkdir -p "$WORK/www/actuator"
echo '{"status":"UP"}' >"$WORK/www/actuator/health"
echo '{"app":{"version":"test"}}' >"$WORK/www/actuator/info"
python3 -m http.server "$PORT" --bind 127.0.0.1 --directory "$WORK/www" >"$WORK/http.log" 2>&1 &
SERVER_PID=$!

PREV_ID="sha256:dddddddddddd0000000000000000000000000000000000000000000000000000"
DEPLOY="$WORK/opt/memocards"
failures=0
OUT=""
RC=0

# Variables of the case, set before run_case: PG (answers of the postgres healthcheck), APP_STATUS (answers of the app
# container status), GRAFANA (answers of the Grafana healthcheck), GRAFANA_ENABLED (true or false, the playbook default
# when empty), PREV (id of the image that ran before, empty for a first deploy), TAGS (ansible-playbook --tags),
# CHECK (--check for a dry run).
PG="healthy" APP_STATUS="running" PREV="$PREV_ID" TAGS="" GRAFANA="healthy" GRAFANA_ENABLED="" APP_VERSION_ARG="" CHECK=""

# Safety: the playbook runs the real prune, compose and rmi tasks. Before it does, the same play settings (become on in
# the play, off by the extra variable, the same PATH) must lead to the fake docker.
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
mkdir -p "$FAKE_DIR"
if ! (cd "$ANS/playbooks" && PATH="$WORK/bin:$PATH" "${ANSIBLE_PLAYBOOK[@]}" -i ../inventory/flow-hosts.ini gate.yml -e ansible_become=false >"$WORK/gate.out" 2>&1); then
	echo "check-deploy-flow: the gate failed, the fake docker is not the one that runs; nothing was run" >&2
	tail -15 "$WORK/gate.out" >&2
	exit 2
fi

run_case() {
	rm -rf -- "$DEPLOY" "$FAKE_DIR"
	mkdir -p "$DEPLOY" "$FAKE_DIR"
	printf 'OLD-ENV\n' >"$DEPLOY/.env"
	printf 'OLD-COMPOSE\n' >"$DEPLOY/docker-compose.yml"
	printf '%s\n' "${PG// /$'\n'}" >"$FAKE_DIR/seq.health.memocards-postgres-prod"
	printf '%s\n' "${APP_STATUS// /$'\n'}" >"$FAKE_DIR/seq.status.memocards-app-prod"
	printf 'healthy\n' >"$FAKE_DIR/seq.health.memocards-app-prod"
	printf '%s\n' "${GRAFANA// /$'\n'}" >"$FAKE_DIR/seq.health.memocards-grafana-prod"
	printf 'running\n' >"$FAKE_DIR/seq.status.memocards-traefik"
	printf 'Status: running, Health: healthy, ExitCode: 0, RestartCount: 0\n' >"$FAKE_DIR/seq.full.memocards-app-prod"
	printf 'ghcr.io/apolenkov/memocards:0.4\n' >"$FAKE_DIR/seq.config.memocards-app-prod"
	if [ -n "$PREV" ]; then printf '%s\n' "$PREV" >"$FAKE_DIR/seq.image.memocards-app-prod"; fi
	printf '%s\n' "2026-12-05 10:00:00 +0000 UTC|aaaaaaaaaaaa|0.5" "2026-12-04 10:00:00 +0000 UTC|bbbbbbbbbbbb|0.4" \
		"2026-12-03 10:00:00 +0000 UTC|cccccccccccc|0.3" "2026-12-02 10:00:00 +0000 UTC|dddddddddddd|0.2" \
		"2026-12-01 10:00:00 +0000 UTC|eeeeeeeeeeee|0.1" >"$FAKE_DIR/images"
	OUT="$(cd "$ANS/playbooks" && PATH="$WORK/bin:$PATH" "${ANSIBLE_PLAYBOOK[@]}" -i ../inventory/flow-hosts.ini deploy.yml \
		-e "@$ANS/secrets.yml" -e ansible_become=false -e "app_deploy_path=$DEPLOY" -e "app_port=$PORT" -e wait_retries=1 -e wait_delay=0 \
		-e rollback_http_retries=1 -e rollback_http_delay=0 ${GRAFANA_ENABLED:+-e "{\"grafana_enabled\": $GRAFANA_ENABLED}"} \
		${APP_VERSION_ARG:+-e "app_version=$APP_VERSION_ARG" -v} ${TAGS:+--tags "$TAGS"} ${CHECK:+--check} 2>&1)" && RC=0 || RC=$?
	printf '%s\n' "$OUT" >"$WORK/last-run.log"
	OUT="$(printf '%s' "$OUT" | sed 's/\\n/ /g' | tr -s ' \n' ' ')"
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
expect_no_log() { if grep -qF -- "$2" "$FAKE_DIR/$3" 2>/dev/null; then bad "$1 (found \"$2\" in $3)"; else ok "$1"; fi; }
expect_count() { # $1 name, $2 pattern, $3 file in FAKE_DIR, $4 expected number of matching lines
	local n=0
	if [ -f "$FAKE_DIR/$3" ]; then n="$(grep -c -- "$2" "$FAKE_DIR/$3" || true)"; fi
	if [ "$n" = "$4" ]; then ok "$1"; else bad "$1 ($n lines match \"$2\" in $3, expected $4)"; fi
}
expect_file() { if [ "$(cat "$2")" = "$3" ]; then ok "$1"; else bad "$1 (got: $(cat "$2"))"; fi; }

echo "--- case 1: a healthy deploy"
PG="healthy" APP_STATUS="running" PREV="$PREV_ID" run_case
expect_rc "the play succeeds" 0
expect_text "the success summary is printed" "Application Deployed Successfully"
expect_text "the summary shows the PostgreSQL state" "PostgreSQL: healthy"
expect_count "docker compose runs once" '^compose ' calls.log 1
expect_log "compose reads the new docker-compose.yml" "services:" compose-files.log
if [ "$(find "$DEPLOY" -maxdepth 1 -name 'docker-compose.yml.*~' | wc -l | tr -d ' ')" = 1 ]; then ok "one backup of docker-compose.yml is kept"; else bad "one backup of docker-compose.yml is kept"; fi
if [ "$(find "$DEPLOY" -maxdepth 1 -name '.env.*~' | wc -l | tr -d ' ')" = 1 ]; then ok "one backup of .env is kept"; else bad "one backup of .env is kept"; fi
expect_log "the image that ran before is read" "inspect image memocards-app-prod" calls.log
expect_text "the summary shows Grafana as ready" "Grafana: READY ✅"
expect_count "Grafana is asked once, by its healthcheck state" 'inspect health memocards-grafana-prod' calls.log 1
expect_count "only the oldest image is removed (the previous one stays)" '^rmi ' calls.log 1
expect_log "the oldest image is removed" "rmi eeeeeeeeeeee" calls.log
if [ "$(jq -r .health_check.postgres "$DEPLOY/deployments/latest.json" 2>/dev/null)" = "healthy" ]; then ok "the deployment history records the PostgreSQL state"; else bad "the deployment history records the PostgreSQL state"; fi
if [ "$(jq -r .health_check.http_health "$DEPLOY/deployments/latest.json" 2>/dev/null)" = "healthy" ]; then ok "the deployment history records the HTTP health"; else bad "the deployment history records the HTTP health ($(jq -r .health_check.http_health "$DEPLOY/deployments/latest.json" 2>/dev/null))"; fi

echo "--- case 2: PostgreSQL never gets healthy, an image ran before"
PG="starting" APP_STATUS="running" PREV="$PREV_ID" run_case
expect_rc "the play fails" fail
expect_text "the gate names the container and the state" "memocards-postgres-prod is starting after 1 retries"
expect_text "the rollback completes" "Deployment failed and rollback completed."
expect_text "the summary names the restored image" "Restored image: ghcr.io/apolenkov/memocards:0.4 ($PREV_ID)"
expect_count "docker compose runs twice: deploy and rollback" '^compose ' calls.log 2
expect_log "the rollback starts the old image by ID" "compose APP_IMAGE=$PREV_ID" calls.log
expect_file ".env is the old one afterwards" "$DEPLOY/.env" "OLD-ENV"
expect_file "docker-compose.yml is the old one afterwards" "$DEPLOY/docker-compose.yml" "OLD-COMPOSE"
# The files that the second compose call (the rollback) found in the deploy directory.
awk -v dir="$WORK" '/^== compose call/ { n++ } n > 0 { print > (dir "/call-" n ".txt") }' "$FAKE_DIR/compose-files.log"
last_compose="$(cat "$WORK/call-2.txt" 2>/dev/null || true)"
if grep -q 'OLD-ENV' <<<"$last_compose" && grep -q 'OLD-COMPOSE' <<<"$last_compose" && ! grep -q 'services:' <<<"$last_compose"; then
	ok "the rollback compose call sees the old .env and the old docker-compose.yml"
else
	bad "the rollback compose call sees the old .env and the old docker-compose.yml"
fi
expect_no_text "the success summary is not printed" "Application Deployed Successfully"

echo "--- case 3: PostgreSQL never gets healthy on a first deploy"
PG="starting" APP_STATUS="running" PREV="" run_case
expect_rc "the play fails" fail
expect_text "the rollback is not attempted" "was NOT ATTEMPTED"
expect_text "the summary asks for manual work" "MANUAL INTERVENTION REQUIRED!"
expect_count "docker compose runs once: no rollback" '^compose ' calls.log 1

echo "--- case 4: the application container keeps restarting"
PG="healthy" APP_STATUS="restarting" PREV="$PREV_ID" run_case
expect_rc "the play fails" fail
expect_text "the wait names the state" "memocards-app-prod is restarting after 1 retries"
expect_text "the wait gives the likely causes" "This usually indicates an application startup error"
expect_text "the rollback completes" "Deployment failed and rollback completed."

# A run limited by tags does not enter the deploy block. The tasks tagged always must not need what only the block sets.
echo "--- case 5: ansible-playbook --tags config (the block does not run)"
PG="healthy" APP_STATUS="running" PREV="$PREV_ID" TAGS="config" run_case
expect_rc "the play succeeds" 0
expect_text "the summary says the PostgreSQL state was not checked" "PostgreSQL: NOT CHECKED"
expect_count "docker compose is not started" '^compose ' calls.log 0
expect_file "docker-compose.yml is replaced" "$DEPLOY/docker-compose.yml" "$(cat "$REPO/docker-compose.yml")"

echo "--- case 6: ansible-playbook --tags history"
PG="healthy" APP_STATUS="running" PREV="$PREV_ID" TAGS="history" run_case
expect_rc "the play succeeds" 0
if [ "$(jq -r .health_check.postgres "$DEPLOY/deployments/latest.json" 2>/dev/null)" = "unknown" ]; then ok "the deployment history says the PostgreSQL state is unknown"; else bad "the deployment history says the PostgreSQL state is unknown"; fi
if [ "$(jq -r .health_check.http_health "$DEPLOY/deployments/latest.json" 2>/dev/null)" = "unknown" ]; then ok "the deployment history says the HTTP check did not run"; else bad "the deployment history says the HTTP check did not run ($(jq -r .health_check.http_health "$DEPLOY/deployments/latest.json" 2>/dev/null))"; fi

# The Grafana check only informs: the play goes on, the summary tells what was seen.
echo "--- case 7: Grafana never gets healthy"
GRAFANA="starting" run_case
expect_rc "the play succeeds" 0
expect_text "the summary shows Grafana as not ready" "Grafana: NOT READY ⚠️"
expect_count "Grafana is asked twice (one retry)" 'inspect health memocards-grafana-prod' calls.log 2
expect_text "the success summary is printed" "Application Deployed Successfully"

echo "--- case 8: Grafana is disabled"
GRAFANA_ENABLED="false" run_case
expect_rc "the play succeeds" 0
expect_text "the summary shows Grafana as disabled" "Grafana: DISABLED"
expect_count "Grafana is not asked" 'memocards-grafana-prod' calls.log 0

# A pinned version, which is also how a rollback by tag is run: the pull and the .env that compose reads carry the tag.
echo "--- case 9: --extra-vars app_version"
APP_VERSION_ARG="0.2" run_case
expect_rc "the play succeeds" 0
expect_text "the pinned tag is pulled" "stub pull of ghcr.io/apolenkov/memocards:0.2"
expect_no_text "latest is not pulled" "stub pull of ghcr.io/apolenkov/memocards:latest"
expect_log "compose reads the pinned tag from .env" "APP_IMAGE=ghcr.io/apolenkov/memocards:0.2" compose-files.log

# The documented dry run from infrastructure/ansible/README.md. The preflight probes are read-only and must run in check
# mode (a command is skipped there by default, and the disk parse then fails on an empty stdout_lines); the deploy block
# must not run at all. Nothing on the server may change: no compose call, the same .env and docker-compose.yml.
echo "--- case 10: --check (the documented dry run)"
CHECK="--check" run_case
CHECK=""
expect_rc "the check run succeeds" 0
expect_text "the preflight passes in check mode" "Pre-Deployment Checks - PASSED"
expect_text "the check reads the disk space" "Disk space: 90 GB available"
expect_text "Grafana is reported as not checked" "Grafana: NOT CHECKED"
expect_text "the check reports that nothing changed" "Check Mode: No Changes Were Made"
expect_no_text "the deploy summary is not printed" "Application Deployed Successfully"
expect_count "docker compose is not started" '^compose ' calls.log 0
expect_file ".env is not rewritten" "$DEPLOY/.env" "OLD-ENV"
expect_file "docker-compose.yml is not rewritten" "$DEPLOY/docker-compose.yml" "OLD-COMPOSE"

# The summary is tagged always, so it also runs when the tags skip the preflight that sets its values: a check run
# limited to history must print what was not checked instead of failing on an undefined variable.
echo "--- case 11: --check --tags history"
TAGS="history" CHECK="--check" run_case
TAGS="" CHECK=""
expect_rc "the check run with --tags history succeeds" 0
expect_text "the check summary says the disk space was not checked" "Disk space: NOT CHECKED"
expect_no_text "the deploy summary is not printed" "Application Deployed Successfully"

if [ "$failures" -ne 0 ]; then
	echo "check-deploy-flow: $failures check(s) failed" >&2
	exit 1
fi
echo "check-deploy-flow: all checks passed"
