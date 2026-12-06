#!/usr/bin/env bash
# Checks which local images deploy.yml removes after a deploy.
#
# docker images prints the newest image first. The playbook used to drop all but the last three entries of that list,
# so the three oldest images stayed and the previous release went first. The choice is now the variable images_to_remove
# in inventory/group_vars/all.yml: the lines are sorted by creation time, the newest image_keep_count ids stay, an id with
# several tags counts once, and the image that ran before the deploy stays (the rescue block starts it again).
# This script evaluates that variable with ansible-core on localhost for sample outputs of docker images. No host is
# contacted and docker is not needed.
#
# Usage: scripts/check-image-trim.sh
# Needs: jq, and ansible (found on PATH, or run through uvx or pipx).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GROUP_VARS="$ROOT/infrastructure/ansible/inventory/group_vars/all.yml"
DEPLOY="$ROOT/infrastructure/ansible/playbooks/deploy.yml"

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

# The variable is only half of the choice: the task that lists the images must print the fields the expression reads
# (created|id|tag, in UTC) and the removal loop must use the variable. These are text checks on deploy.yml.
check_deploy_has() {
  if grep -qF -- "$2" "$DEPLOY"; then
    printf 'ok    %-58s %s\n' "$1" "$2"
  else
    printf 'FAIL  %-58s missing in deploy.yml: %s\n' "$1" "$2"
    failures=$((failures + 1))
  fi
}
check_deploy_has "deploy.yml lists created|id|tag"            '{{.CreatedAt}}|{{.ID}}|{{.Tag}}'
check_deploy_has "deploy.yml lists the images in UTC"         'TZ: UTC'
check_deploy_has "deploy.yml removes the images of the variable" 'loop: "{{ images_to_remove }}"'

if [ "$failures" -ne 0 ]; then
  echo "check-image-trim: $failures check(s) failed" >&2
  exit 1
fi
echo "check-image-trim: all checks passed"
