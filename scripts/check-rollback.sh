#!/usr/bin/env bash
# Checks the rollback of deploy.yml: infrastructure/ansible/tasks/rollback.yml, which the rescue block imports.
#
# The rescue used to restore the old .env but not docker-compose.yml, waited for the health of the old container with a
# command that always failed, and printed "completed" after a first deploy that restored nothing. This script runs the
# real tasks file with ansible-core on localhost against a fake docker (see lib-fake-docker.sh) and a local HTTP
# server, with real backup files and a deploy directory in a temporary folder. It checks that both files are put back
# BEFORE docker compose starts the previous image by ID, that the summary says what really happened, and that no task
# fails before the summary is printed.
#
# ROLLBACK_TASKS=file runs another tasks file against the same cases, to see the checks fail on the old logic.
# Usage: scripts/check-rollback.sh
# Needs: ansible-core (found on PATH, or run through uvx or pipx), jq, and python3 for the HTTP server. No docker, no host.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TASKS="${ROLLBACK_TASKS:-$ROOT/infrastructure/ansible/tasks/rollback.yml}"

command -v python3 >/dev/null 2>&1 || { echo "check-rollback: python3 is required" >&2; exit 2; }
command -v jq >/dev/null 2>&1 || { echo "check-rollback: jq is required" >&2; exit 2; }
# shellcheck source=scripts/lib-ansible.sh
. "$ROOT/scripts/lib-ansible.sh"
# shellcheck source=scripts/lib-fake-docker.sh
. "$ROOT/scripts/lib-fake-docker.sh"
find_ansible check-rollback

WORK="$(mktemp -d)"
SERVER_PID=""
cleanup() {
  if [ -n "$SERVER_PID" ]; then kill "$SERVER_PID" 2>/dev/null || true; fi
  if [ -n "$WORK" ]; then rm -rf -- "$WORK"; fi
}
trap cleanup EXIT
make_fake_docker "$WORK"
export FAKE_DIR="$WORK/state"
export ANSIBLE_HOME="$WORK/.ansible" ANSIBLE_NOCOLOR=1 ANSIBLE_LOCALHOST_WARNING=False ANSIBLE_INVENTORY_UNPARSED_WARNING=False
export ANSIBLE_RETRY_FILES_ENABLED=False ANSIBLE_CONFIG="$WORK/ansible.cfg"
printf '[defaults]\n' >"$WORK/ansible.cfg"

# Two free ports: a local server answers 200 on one, nothing listens on the other.
read -r PORT_UP PORT_DOWN < <(python3 -c '
import socket
socks = [socket.socket() for _ in range(2)]
for s in socks:
    s.bind(("127.0.0.1", 0))
print(*[s.getsockname()[1] for s in socks])')
mkdir -p "$WORK/www/actuator"
echo '{"status":"UP"}' >"$WORK/www/actuator/health"
python3 -m http.server "$PORT_UP" --bind 127.0.0.1 --directory "$WORK/www" >"$WORK/http.log" 2>&1 &
SERVER_PID=$!

cat >"$WORK/test.yml" <<YML
---
- name: rollback.yml against a fake docker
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

    # The failed deploy has run its waits before the rescue starts: the app container looked fine then. The rollback must
    # not read this old record as its own result.
    - name: Seed wait_results as the failed deploy left it
      ansible.builtin.set_fact:
        wait_results:
          memocards-app-prod: {state: healthy, ok: true}

    - name: The rollback under test
      ansible.builtin.import_tasks: $TASKS
YML

PREV_ID="sha256:1111111111111111111111111111111111111111111111111111111111111111"
failures=0
OUT=""

# Variables of the case, set before run_case: HEALTH (answers of docker inspect, spaces between), PREV (id of the image
# that ran before, empty for a first deploy), ENVBAK and COMPBAK (1: the file was replaced and has a backup), UP (1: a
# server answers 200 on the port), COMPOSE_RC (exit code of docker compose).
HEALTH="healthy" PREV="$PREV_ID" ENVBAK=1 COMPBAK=1 UP=0 COMPOSE_RC=0

backup_json() { # $1 1 or 0, $2 file
  if [ "$1" = 1 ]; then jq -cn --arg f "$2" '{backup_file: $f}'; else echo '{}'; fi
}

run_case() {
  local deploy="$WORK/deploy" vars="$WORK/vars.json" port
  rm -rf -- "$deploy" "$WORK/backup" "$FAKE_DIR"
  mkdir -p "$deploy" "$WORK/backup" "$FAKE_DIR"
  printf 'NEW-ENV\n' >"$deploy/.env"
  printf 'NEW-COMPOSE\n' >"$deploy/docker-compose.yml"
  printf 'OLD-ENV\n' >"$WORK/backup/env.bak"
  printf 'OLD-COMPOSE\n' >"$WORK/backup/compose.bak"
  printf '%s\n' "${HEALTH// /$'\n'}" >"$FAKE_DIR/seq.health.memocards-app-prod"
  printf '%s\n' "$COMPOSE_RC" >"$FAKE_DIR/compose.rc"
  port="$PORT_DOWN"
  if [ "$UP" = "1" ]; then port="$PORT_UP"; fi
  jq -n --arg deploy "$deploy" --arg port "$port" --arg prev "$PREV" \
    --argjson env "$(backup_json "$ENVBAK" "$WORK/backup/env.bak")" \
    --argjson comp "$(backup_json "$COMPBAK" "$WORK/backup/compose.bak")" \
    '{app_deploy_path: $deploy, app_port: $port, domain: "app.example.test", app_image_ref: "ghcr.io/apolenkov/memocards:0.5",
      env_file_result: $env, compose_file_result: $comp, current_image_id: {stdout: $prev},
      current_image_backup: {stdout: (if $prev == "" then "" else "ghcr.io/apolenkov/memocards:0.4" end)}}' >"$vars"
  OUT="$(cd "$WORK" && PATH="$WORK/bin:$PATH" "${ANSIBLE_PLAYBOOK[@]}" test.yml -e "@$vars" \
    -e wait_retries=2 -e wait_delay=0 -e rollback_http_retries=1 -e rollback_http_delay=0 2>&1)" || true
  OUT="$(printf '%s' "$OUT" | sed 's/\\n/ /g' | tr -s ' \n' ' ')"
}

ok() { printf 'ok    %s\n' "$1"; }
bad() { printf 'FAIL  %s\n' "$1"; failures=$((failures + 1)); }
expect_text() { if grep -qF -- "$2" <<<"$OUT"; then ok "$1"; else bad "$1 (no \"$2\" in the output)"; fi; }
expect_no_text() { if grep -qF -- "$2" <<<"$OUT"; then bad "$1 (found \"$2\")"; else ok "$1"; fi; }
# The summary is the only failure: no task fails before it, so the summary is printed.
expect_only_summary_fails() {
  local n s
  n="$( { grep -o 'fatal: \[localhost\]' <<<"$OUT" || true; } | wc -l | tr -d ' ')"
  s="$( { grep -oF 'Deployment failed and rollback' <<<"$OUT" || true; } | wc -l | tr -d ' ')"
  if [ "$n" = "1" ] && [ "$s" -ge 1 ]; then ok "$1"; else bad "$1 ($n failed task(s), summary printed $s time(s))"; fi
}
expect_file() { if [ "$(cat "$2")" = "$3" ]; then ok "$1"; else bad "$1 (got: $(cat "$2"))"; fi; }
expect_log() { if grep -qF -- "$2" "$FAKE_DIR/$3" 2>/dev/null; then ok "$1"; else bad "$1 (no \"$2\" in $3)"; fi; }
expect_no_log() { if grep -qF -- "$2" "$FAKE_DIR/$3" 2>/dev/null; then bad "$1 (found \"$2\" in $3)"; else ok "$1"; fi; }

echo "--- case 1: the previous image is healthy again, both files had backups"
HEALTH="starting healthy" PREV="$PREV_ID" ENVBAK=1 COMPBAK=1 UP=0 COMPOSE_RC=0 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says completed" "Deployment failed and rollback completed."
expect_text "summary says that compose started the previous image" "Docker Compose: started the previous image"
expect_text "summary names the restored image" "Restored image: ghcr.io/apolenkov/memocards:0.4 ($PREV_ID)"
expect_log "compose starts the previous image by ID" "compose APP_IMAGE=$PREV_ID" calls.log
expect_log ".env is the old one when compose starts" "OLD-ENV" compose-files.log
expect_log "docker-compose.yml is the old one when compose starts" "OLD-COMPOSE" compose-files.log
expect_no_log "no new file is read by compose" "NEW-" compose-files.log
expect_file ".env stays restored" "$WORK/deploy/.env" "OLD-ENV"
expect_file "docker-compose.yml stays restored" "$WORK/deploy/docker-compose.yml" "OLD-COMPOSE"
first_compose="$(grep -n '^compose ' "$FAKE_DIR/calls.log" | head -1 | cut -d: -f1 || true)"
first_inspect="$(grep -n '^inspect health ' "$FAKE_DIR/calls.log" | head -1 | cut -d: -f1 || true)"
if [ -n "$first_compose" ] && [ -n "$first_inspect" ] && [ "$first_compose" -lt "$first_inspect" ]; then
  ok "the health is asked after compose started the old image"
else
  bad "the health is asked after compose started the old image (compose line ${first_compose:-none}, inspect line ${first_inspect:-none})"
fi

echo "--- case 2: no file changed, so there are no backups"
HEALTH="healthy" PREV="$PREV_ID" ENVBAK=0 COMPBAK=0 UP=0 COMPOSE_RC=0 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says completed" "Deployment failed and rollback completed."
expect_log "files are left as they were: .env" "NEW-ENV" compose-files.log
expect_log "files are left as they were: docker-compose.yml" "NEW-COMPOSE" compose-files.log

echo "--- case 3: the old container stays unhealthy and nothing answers on HTTP"
HEALTH="unhealthy" PREV="$PREV_ID" ENVBAK=1 COMPBAK=1 UP=0 COMPOSE_RC=0 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says FAILED" "Deployment failed and rollback FAILED."
expect_text "summary shows the real docker health" "Docker Health: unhealthy"
expect_text "summary asks for manual work" "MANUAL INTERVENTION REQUIRED!"
expect_no_text "summary does not name a restored image" "Restored image"

echo "--- case 4: first deploy, no image ran before, and something answers 200 on the port"
HEALTH="healthy" PREV="" ENVBAK=1 COMPBAK=1 UP=1 COMPOSE_RC=0 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says not attempted" "was NOT ATTEMPTED"
expect_no_text "summary does not say completed" "rollback completed"
expect_no_log "compose is not started" "compose " calls.log
expect_no_log "the health of a container is not asked" "inspect health" calls.log
expect_text "summary asks for manual work" "MANUAL INTERVENTION REQUIRED!"

echo "--- case 5: docker cannot tell the health, but HTTP answers 200"
HEALTH="ERROR" PREV="$PREV_ID" ENVBAK=1 COMPBAK=1 UP=1 COMPOSE_RC=0 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says completed" "Deployment failed and rollback completed."

echo "--- case 6: docker compose fails during the rollback"
HEALTH="unhealthy" PREV="$PREV_ID" ENVBAK=1 COMPBAK=1 UP=0 COMPOSE_RC=1 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says FAILED" "Deployment failed and rollback FAILED."

# The container of the failed deploy can be up and healthy when docker compose fails. Its health says nothing about the
# rollback: the summary must not call the rollback completed or name a restored image.
echo "--- case 7: docker compose fails during the rollback, the container is healthy and HTTP answers 200"
HEALTH="healthy" PREV="$PREV_ID" ENVBAK=1 COMPBAK=1 UP=1 COMPOSE_RC=1 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says FAILED" "Deployment failed and rollback FAILED."
expect_text "summary shows the exit code of compose" "Docker Compose: failed, exit code 1"
expect_text "summary asks for manual work" "MANUAL INTERVENTION REQUIRED!"
expect_no_text "summary does not name a restored image" "Restored image"
expect_no_text "summary does not say completed" "rollback completed"
expect_no_log "the health of the container is not asked after a failed compose" "inspect health" calls.log

echo "--- case 8: docker compose fails during the rollback, docker cannot tell the health, HTTP answers 200"
HEALTH="ERROR" PREV="$PREV_ID" ENVBAK=1 COMPBAK=1 UP=1 COMPOSE_RC=1 run_case
expect_only_summary_fails "only the summary fails"
expect_text "summary says FAILED" "Deployment failed and rollback FAILED."

if [ "$failures" -ne 0 ]; then
  echo "check-rollback: $failures check(s) failed" >&2
  exit 1
fi
echo "check-rollback: all checks passed"
