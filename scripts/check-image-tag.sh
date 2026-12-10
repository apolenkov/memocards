#!/usr/bin/env bash
# Checks that the image tag reaches docker compose.
#
# The production image is chosen in three places: the Ansible variables (app_image, app_version),
# the template roles/app/templates/env.prod.j2 that writes APP_IMAGE, and the image line of docker-compose.yml.
# A tag lost in any one of them makes a pinned deploy and a rollback by tag start latest without any error.
# This script renders the real template with Ansible on localhost (no host is contacted, no secret is read),
# lets docker compose resolve the real compose files with the rendered file as the server does, and compares
# the image of the app service with the expected one.
#
# Usage: scripts/check-image-tag.sh
# Needs: docker compose, jq, and ansible (found on PATH, or run through uvx or pipx).
set -euo pipefail

# A variable exported in the shell outranks the environment file and would make the compose checks fail.
unset APP_IMAGE APP_VERSION

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANSIBLE_DIR="$ROOT/infrastructure/ansible"
REPO="ghcr.io/apolenkov/memocards"
DIGEST="sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

for tool in docker jq; do
  command -v "$tool" >/dev/null 2>&1 || { echo "check-image-tag: $tool is required" >&2; exit 2; }
done
# shellcheck source=scripts/lib-ansible.sh
. "$ROOT/scripts/lib-ansible.sh"
find_ansible check-image-tag

WORK="$(mktemp -d)"
trap '[ -n "$WORK" ] && rm -rf -- "$WORK"' EXIT
export ANSIBLE_HOME="$WORK/.ansible" ANSIBLE_NOCOLOR=1 ANSIBLE_LOCALHOST_WARNING=False ANSIBLE_INVENTORY_UNPARSED_WARNING=False

# The compose files are copied next to the rendered environment file, the layout of /opt/memocards on the server.
mkdir "$WORK/app"
cp "$ROOT"/docker-compose.yml "$ROOT"/docker-compose.infrastructure.yml "$ROOT"/docker-compose.prod.yml "$WORK/app/"

failures=0
report() { # $1 name, $2 expected, $3 actual
  if [ "$2" = "$3" ]; then
    printf 'ok    %-52s %s\n' "$1" "$3"
  else
    printf 'FAIL  %-52s expected %s, got %s\n' "$1" "$2" "$3"
    failures=$((failures + 1))
  fi
}

# Renders env.prod.j2 with the real group_vars; $1 is a JSON object of extra variables (--extra-vars outrank group_vars).
render_env() {
  local dummies='{"secret_demo_admin_password":"x","secret_demo_user_password":"x","secret_test_user_password":"x"}'
  (cd "$WORK" && "${ANSIBLE[@]}" localhost -i localhost, -c local -m ansible.builtin.template \
    -a "src=$ANSIBLE_DIR/roles/app/templates/env.prod.j2 dest=$WORK/app/.env mode=0600" \
    -e "@$ANSIBLE_DIR/inventory/group_vars/all.yml" -e "$dummies" -e "$1" \
    -e ansible_python_interpreter=auto_silent >"$WORK/ansible.log" 2>&1) || {
    echo "check-image-tag: ansible could not render the template:" >&2
    cat "$WORK/ansible.log" >&2
    exit 1
  }
}

# Image of the app service as docker compose resolves it for production, the way deploy.yml starts it.
prod_image() {
  (cd "$WORK/app" && docker compose -p memocards-prod -f docker-compose.yml -f docker-compose.infrastructure.yml \
    -f docker-compose.prod.yml --profile prod config --format json | jq -r '.services.app.image')
}

# Ansible variables to the image that docker compose runs.
check_deploy() { # $1 name, $2 extra vars as JSON, $3 expected image
  render_env "$2"
  report "deploy: $1" "$3" "$(prod_image)"
}

check_deploy "defaults"                               '{}'                                                            "$REPO:latest"
check_deploy "app_version=0.1"                        '{"app_version":"0.1"}'                                         "$REPO:0.1"
check_deploy "app_version is empty"                   '{"app_version":""}'                                            "$REPO:latest"
check_deploy "app_image with a tag"                   "{\"app_image\":\"$REPO:0.2\"}"                                 "$REPO:0.2"
check_deploy "tag in app_image wins over app_version" "{\"app_image\":\"$REPO:0.2\",\"app_version\":\"0.1\"}"         "$REPO:0.2"
check_deploy "app_image with a digest"                "{\"app_image\":\"$REPO@$DIGEST\"}"                             "$REPO@$DIGEST"
check_deploy "registry with a port, app_version=0.3"  '{"app_image":"localhost:5000/memocards","app_version":"0.3"}'  "localhost:5000/memocards:0.3"

# A release tag carries dots and hyphens. It must arrive whole on every path: a reference that is split on
# either character, or on the colon of a registry port, starts a different image.
for tag in v1.2.3-rc.1 sha-abc1234; do
  check_deploy "app_version=$tag"                     "{\"app_version\":\"$tag\"}"                                      "$REPO:$tag"
  check_deploy "app_image tag $tag"                   "{\"app_image\":\"$REPO:$tag\"}"                                  "$REPO:$tag"
  check_deploy "registry with a port, $tag"           "{\"app_image\":\"localhost:5000/memocards\",\"app_version\":\"$tag\"}" "localhost:5000/memocards:$tag"
  check_deploy "registry with a port in app_image, $tag" "{\"app_image\":\"localhost:5000/memocards:$tag\"}"            "localhost:5000/memocards:$tag"
done

# The rollback (tasks/rollback.yml, imported by the rescue block of deploy.yml) starts the previous image with APP_IMAGE set
# to its ID in the process environment, after it put the old .env and docker-compose.yml back. docker compose lets the process environment outrank the .env file, so the old image starts
# even when the .env names only a repository or still names the failed release.
render_env '{"app_version":"0.9"}'
report "rescue: .env names the failed release"       "$REPO:0.9" "$(prod_image)"
report "rescue: APP_IMAGE=<image id> outranks .env"  "$DIGEST"   "$(APP_IMAGE=$DIGEST prod_image)"

# The image line of docker-compose.yml alone, without the playbooks (local runs read env.sample copied to .env).
dev_image() { # $1 env file
  (cd "$WORK/app" && docker compose --env-file "$1" -f docker-compose.yml --profile dev config --format json | jq -r '.services.app.image')
}
grep -v '^APP_IMAGE=' "$ROOT/env.sample" >"$WORK/app/unset.env"
{ cat "$WORK/app/unset.env"; echo "APP_VERSION=0.5"; } >"$WORK/app/version.env"
{ cat "$WORK/app/unset.env"; echo "APP_IMAGE=$REPO:0.7"; echo "APP_VERSION=0.5"; } >"$WORK/app/full.env"
report "compose: env.sample as shipped"               "$REPO:latest" "$(dev_image "$ROOT/env.sample")"
report "compose: APP_IMAGE unset, APP_VERSION=0.5"    "$REPO:0.5"    "$(dev_image "$WORK/app/version.env")"
report "compose: APP_IMAGE is a full reference, wins" "$REPO:0.7"    "$(dev_image "$WORK/app/full.env")"
for tag in v1.2.3-rc.1 sha-abc1234; do
  { cat "$WORK/app/unset.env"; echo "APP_VERSION=$tag"; } >"$WORK/app/version.env"
  { cat "$WORK/app/unset.env"; echo "APP_IMAGE=$REPO:$tag"; } >"$WORK/app/full.env"
  report "compose: APP_VERSION=$tag"                  "$REPO:$tag"   "$(dev_image "$WORK/app/version.env")"
  report "compose: APP_IMAGE tag $tag"                "$REPO:$tag"   "$(dev_image "$WORK/app/full.env")"
done

# The playbooks and roles take the image from app_image_ref. A bare app_image there pulls an image without the tag,
# and a task that sets app_image or app_image_ref itself is ignored when --extra-vars give the same name.
# The guard is textual. It does not run the tasks, and it does not see a value set in a vars file of a role or in a
# flow-style mapping, so a change of variable precedence needs a review of its own.
if grep -rnE '\{\{ *app_image *\}\}|^ +app_image(_ref)? *: *[^ {]' "$ANSIBLE_DIR/playbooks" "$ANSIBLE_DIR/roles" "$ANSIBLE_DIR/tasks"; then
  echo "FAIL  playbooks, roles and tasks must use app_image_ref and must not set app_image or app_image_ref (see the lines above)"
  failures=$((failures + 1))
else
  printf 'ok    %-52s %s\n' "playbooks, roles and tasks use app_image_ref" "no bare app_image, no override"
fi

if [ "$failures" -ne 0 ]; then
  echo "check-image-tag: $failures check(s) failed" >&2
  exit 1
fi
echo "check-image-tag: all checks passed"
