#!/usr/bin/env bash
# Checks which local images deploy.yml and the app role remove after a deploy.
#
# docker images prints the newest image first. The playbook used to drop all but the last three entries of that list,
# so the three oldest images stayed and the previous release went first. The choice is now the variable images_to_remove
# in inventory/group_vars/all.yml: the lines are sorted by creation time, the newest image_keep_count ids stay, an id with
# several tags counts once, and the image that ran before the deploy stays (the rescue block starts it again).
# The role app used to trim by tag lines with a shell pipeline of its own and now shares the tasks (tasks/trim_images.yml).
# This script evaluates the variable with ansible-core on localhost for sample outputs of docker images, then runs the
# shared tasks against a fake docker. No host is contacted and docker is not needed.
#
# Usage: scripts/check-image-trim.sh
# Needs: jq, and ansible (found on PATH, or run through uvx or pipx).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GROUP_VARS="$ROOT/infrastructure/ansible/inventory/group_vars/all.yml"
DEPLOY="$ROOT/infrastructure/ansible/playbooks/deploy.yml"
ROLE="$ROOT/infrastructure/ansible/roles/app/tasks/main.yml"
SHARED="$ROOT/infrastructure/ansible/tasks/trim_images.yml"

command -v jq >/dev/null 2>&1 || { echo "check-image-trim: jq is required" >&2; exit 2; }
# shellcheck source=scripts/lib-ansible.sh
. "$ROOT/scripts/lib-ansible.sh"
find_ansible check-image-trim

WORK="$(mktemp -d)"
trap '[ -n "$WORK" ] && rm -rf -- "$WORK"' EXIT
export ANSIBLE_HOME="$WORK/.ansible" ANSIBLE_NOCOLOR=1 ANSIBLE_LOCALHOST_WARNING=False ANSIBLE_INVENTORY_UNPARSED_WARNING=False

failures=0

# $1 name, $2 JSON list of docker images lines, $3 id of the image that ran before ("" when none), $4 expected JSON list,
# $5 optional extra variable as key=value (it reaches Ansible as a string, like --extra-vars on the command line)
check_trim() {
  local vars actual extra=()
  if [ -n "${5:-}" ]; then extra=(-e "$5"); fi
  vars="$(jq -cn --argjson lines "$2" --arg prev "$3" \
    '{docker_images_list: {stdout_lines: $lines}, current_image_id: {stdout: $prev}}')"
  actual="$(cd "$WORK" && "${ANSIBLE[@]}" localhost -i localhost, -c local -m ansible.builtin.debug -a 'var=images_to_remove' \
    -e "@$GROUP_VARS" -e "$vars" ${extra[@]+"${extra[@]}"} -e ansible_python_interpreter=auto_silent 2>"$WORK/ansible.err" \
    | sed '1s/^[^{]*//' | jq -c '.images_to_remove')" || {
    echo "check-image-trim: ansible could not evaluate images_to_remove:" >&2
    cat "$WORK/ansible.err" >&2
    exit 1
  }
  if [ "$actual" = "$4" ]; then
    printf 'ok    %-58s %s\n' "$1" "$actual"
  else
    printf 'FAIL  %-58s expected %s, got %s\n' "$1" "$4" "$actual"
    failures=$((failures + 1))
  fi
}

# Five images, newest first as docker prints them: 0.5 is the newest, 0.1 the oldest.
NEWEST_FIRST='[
  "2026-12-05 10:00:00 +0000 UTC|aaaaaaaaaaaa|0.5",
  "2026-12-04 10:00:00 +0000 UTC|bbbbbbbbbbbb|0.4",
  "2026-12-03 10:00:00 +0000 UTC|cccccccccccc|0.3",
  "2026-12-02 10:00:00 +0000 UTC|dddddddddddd|0.2",
  "2026-12-01 10:00:00 +0000 UTC|eeeeeeeeeeee|0.1"
]'
# The same lines in another order: the result must not depend on the order of docker's output.
SHUFFLED='[
  "2026-12-02 10:00:00 +0000 UTC|dddddddddddd|0.2",
  "2026-12-05 10:00:00 +0000 UTC|aaaaaaaaaaaa|0.5",
  "2026-12-01 10:00:00 +0000 UTC|eeeeeeeeeeee|0.1",
  "2026-12-03 10:00:00 +0000 UTC|cccccccccccc|0.3",
  "2026-12-04 10:00:00 +0000 UTC|bbbbbbbbbbbb|0.4"
]'

check_trim "five images: the two oldest go"                  "$NEWEST_FIRST" ""  '["dddddddddddd","eeeeeeeeeeee"]'
check_trim "same lines in another order"                     "$SHUFFLED"     ""  '["dddddddddddd","eeeeeeeeeeee"]'
check_trim "the image that ran before the deploy stays"      "$NEWEST_FIRST" "sha256:dddddddddddd0000000000000000000000000000000000000000000000000000" '["eeeeeeeeeeee"]'
check_trim "the previous image is already one of the newest" "$NEWEST_FIRST" "sha256:bbbbbbbbbbbb0000000000000000000000000000000000000000000000000000" '["dddddddddddd","eeeeeeeeeeee"]'
check_trim "three images: nothing goes"                      '["2026-12-05 10:00:00 +0000 UTC|aaaaaaaaaaaa|0.5","2026-12-04 10:00:00 +0000 UTC|bbbbbbbbbbbb|0.4","2026-12-03 10:00:00 +0000 UTC|cccccccccccc|0.3"]' "" '[]'
check_trim "no images: nothing goes"                         '[]'            ""  '[]'
# One id with two tags counts once: four ids, so one goes.
check_trim "two tags of one id count once" '[
  "2026-12-05 10:00:00 +0000 UTC|aaaaaaaaaaaa|latest",
  "2026-12-05 10:00:00 +0000 UTC|aaaaaaaaaaaa|0.5",
  "2026-12-04 10:00:00 +0000 UTC|bbbbbbbbbbbb|0.4",
  "2026-12-03 10:00:00 +0000 UTC|cccccccccccc|0.3",
  "2026-12-02 10:00:00 +0000 UTC|dddddddddddd|0.2"]' "" '["dddddddddddd"]'

# image_keep_count given on the command line is a string: the slice must still work.
check_trim "image_keep_count=2 from --extra-vars (a string)"  "$NEWEST_FIRST" ""  '["cccccccccccc","dddddddddddd","eeeeeeeeeeee"]' "image_keep_count=2"
# A value that is not a number counts as 3. Zero and negative numbers keep one image: the newest.
check_trim "image_keep_count=abc counts as 3"                 "$NEWEST_FIRST" ""  '["dddddddddddd","eeeeeeeeeeee"]' "image_keep_count=abc"
check_trim "image_keep_count=0 still keeps the newest"        "$NEWEST_FIRST" ""  '["bbbbbbbbbbbb","cccccccccccc","dddddddddddd","eeeeeeeeeeee"]' "image_keep_count=0"
check_trim "image_keep_count=-5 still keeps the newest"       "$NEWEST_FIRST" ""  '["bbbbbbbbbbbb","cccccccccccc","dddddddddddd","eeeeeeeeeeee"]' "image_keep_count=-5"

# The variable is only half of the choice. The tasks that list the images and remove them are shared by deploy.yml and
# roles/app (tasks/trim_images.yml). They are run here against a fake docker (see lib-fake-docker.sh): what is listed,
# in UTC, and which images are removed. The playbook gives the previous image as current_image_id. The role gives it as
# app_current_image_id and maps it to current_image_id when it imports the file, or gives nothing when the capture task
# did not run (ansible-playbook --tags cleanup alone would still capture it, see the text checks below).
# shellcheck source=scripts/lib-fake-docker.sh
. "$ROOT/scripts/lib-fake-docker.sh"
make_fake_docker "$WORK"
export FAKE_DIR="$WORK/state"
export ANSIBLE_RETRY_FILES_ENABLED=False ANSIBLE_CONFIG="$WORK/ansible.cfg"
printf '[defaults]\n' >"$WORK/ansible.cfg"

for style in playbook role; do
  extra_vars=""
  if [ "$style" = role ]; then
    extra_vars='
      vars:
        current_image_id: "{{ app_current_image_id | default({}) }}"'
  fi
  cat >"$WORK/run-$style.yml" <<YML
---
- name: trim_images.yml against a fake docker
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

    - name: The shared tasks
      ansible.builtin.import_tasks: $SHARED${extra_vars}
YML
done

# $1 name, $2 style (playbook or role), $3 id of the image that ran before ("" none, "-" not captured at all),
# $4 ids that must be removed, in order ("-" none), $5 result of the play (0 or fail), $6 exit code of docker rmi
check_run() {
  local name="$1" style="$2" prev="$3" want="$4" result="$5" rmirc="$6" prevjson="" rc=0 got id
  rm -rf -- "$FAKE_DIR"
  mkdir -p "$FAKE_DIR"
  # The oldest first: the order of docker's output must not matter.
  printf '%s\n' "2026-12-01 10:00:00 +0000 UTC|eeeeeeeeeeee|0.1" "2026-12-02 10:00:00 +0000 UTC|dddddddddddd|0.2" \
    "2026-12-03 10:00:00 +0000 UTC|cccccccccccc|0.3" "2026-12-04 10:00:00 +0000 UTC|bbbbbbbbbbbb|0.4" \
    "2026-12-05 10:00:00 +0000 UTC|aaaaaaaaaaaa|0.5" >"$FAKE_DIR/images"
  for id in aaaaaaaaaaaa bbbbbbbbbbbb cccccccccccc dddddddddddd eeeeeeeeeeee; do printf '%s\n' "$rmirc" >"$FAKE_DIR/rmi.rc.$id"; done
  if [ "$prev" != "-" ]; then
    prevjson="$(jq -cn --arg v "$prev" --arg style "$style" \
      '{($style | if . == "role" then "app_current_image_id" else "current_image_id" end): {stdout: $v}}')"
  else
    prevjson='{}'
  fi
  (cd "$WORK" && PATH="$WORK/bin:$PATH" "${ANSIBLE_PLAYBOOK[@]}" "run-$style.yml" -e "@$GROUP_VARS" -e "$prevjson" >"$WORK/run.out" 2>&1) || rc=$?
  got="$(grep '^rmi ' "$FAKE_DIR/calls.log" 2>/dev/null | cut -d' ' -f2 | tr '\n' ' ' | sed 's/ $//' || true)"
  [ -n "$got" ] || got="-"
  if { [ "$result" = "0" ] && [ "$rc" -ne 0 ]; } || { [ "$result" != "0" ] && [ "$rc" -eq 0 ]; }; then
    printf 'FAIL  %-58s play rc %s, wanted %s\n' "$name" "$rc" "$result"
    tail -8 "$WORK/run.out" >&2
    failures=$((failures + 1))
  elif [ "$got" != "$want" ]; then
    printf 'FAIL  %-58s docker rmi for [%s], expected [%s]\n' "$name" "$got" "$want"
    failures=$((failures + 1))
  elif ! grep -q '^images TZ=UTC ' "$FAKE_DIR/calls.log"; then
    printf 'FAIL  %-58s docker images was not run with TZ=UTC\n' "$name"
    failures=$((failures + 1))
  else
    printf 'ok    %-58s docker rmi for [%s]\n' "$name" "$got"
  fi
}

check_run "playbook: the two oldest go"                      playbook ""                    "dddddddddddd eeeeeeeeeeee" 0 0
check_run "playbook: the image that ran before stays"        playbook "sha256:dddddddddddd0000000000000000000000000000000000000000000000000000" "eeeeeeeeeeee" 0 0
check_run "role: the two oldest go (nothing captured)"       role     "-"                   "dddddddddddd eeeeeeeeeeee" 0 0
check_run "role: the image that ran before stays"            role     "sha256:dddddddddddd0000000000000000000000000000000000000000000000000000" "eeeeeeeeeeee" 0 0
check_run "role: no container ran before (empty capture)"    role     ""                    "dddddddddddd eeeeeeeeeeee" 0 0
check_run "docker rmi rc 1 (image in use) is not an error"   playbook ""                    "dddddddddddd eeeeeeeeeeee" 0 1
check_run "docker rmi rc 2 fails the play (all ids tried)"   playbook ""                    "dddddddddddd eeeeeeeeeeee" fail 2

# Text checks on the wiring.
check_file_has() { # $1 name, $2 file, $3 text
  if grep -qF -- "$3" "$2"; then
    printf 'ok    %-58s %s\n' "$1" "$3"
  else
    printf 'FAIL  %-58s missing in %s: %s\n' "$1" "$(basename "$2")" "$3"
    failures=$((failures + 1))
  fi
}
check_file_lacks() { # $1 name, $2 file, $3 text
  if grep -qF -- "$3" "$2"; then
    printf 'FAIL  %-58s found in %s: %s\n' "$1" "$(basename "$2")" "$3"
    failures=$((failures + 1))
  else
    printf 'ok    %-58s not in %s\n' "$1" "$(basename "$2")"
  fi
}
# $1 name, $2 file, $3 text that must come first, $4 text that must come later
check_before() {
  local a b
  a="$(grep -nF -- "$3" "$2" | head -1 | cut -d: -f1 || true)"
  b="$(grep -nF -- "$4" "$2" | head -1 | cut -d: -f1 || true)"
  if [ -n "$a" ] && [ -n "$b" ] && [ "$a" -lt "$b" ]; then
    printf 'ok    %-58s line %s before line %s\n' "$1" "$a" "$b"
  else
    printf 'FAIL  %-58s "%s" (line %s) is not before "%s" (line %s)\n' "$1" "$3" "${a:-none}" "$4" "${b:-none}"
    failures=$((failures + 1))
  fi
}
check_file_has "shared tasks list created|id|tag"             "$SHARED" '{{.CreatedAt}}|{{.ID}}|{{.Tag}}'
check_file_has "shared tasks list the images in UTC"          "$SHARED" 'TZ: UTC'
check_file_has "shared tasks remove the images of the variable" "$SHARED" 'loop: "{{ images_to_remove }}"'
check_file_has "deploy.yml imports the shared tasks"          "$DEPLOY" 'import_tasks: ../tasks/trim_images.yml'
check_file_has "roles/app imports the shared tasks"           "$ROLE" 'import_tasks: ../../../tasks/trim_images.yml'
check_file_has "roles/app passes the image that ran before"   "$ROLE" 'current_image_id: "{{ app_current_image_id | default({}) }}"'
check_file_lacks "roles/app has no pipeline that trims by tag lines" "$ROLE" 'xargs -r docker rmi'
check_before "deploy.yml reads the running image before compose" "$DEPLOY" 'register: current_image_id' '- name: Deploy application services'
check_before "roles/app reads the running image before compose"  "$ROLE" 'register: app_current_image_id' '- name: Deploy application services'

if [ "$failures" -ne 0 ]; then
  echo "check-image-trim: $failures check(s) failed" >&2
  exit 1
fi
echo "check-image-trim: all checks passed"
