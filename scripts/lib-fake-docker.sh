# shellcheck shell=bash
# Sourced by the check scripts that run ansible tasks against a fake docker.
#
# make_fake_docker DIR  writes DIR/bin/docker and creates DIR/state. The caller puts DIR/bin first in PATH for the
# ansible run only and exports FAKE_DIR=DIR/state. The fake understands exactly the commands the deploy tasks use and
# nothing else (any other command exits 125), so a task that passes shell syntax to docker as arguments fails here as
# it fails on a server:
#   docker --version                         prints FAKE-DOCKER, the gate of the test plays
#   docker inspect --format F NAME           F is one of {{.State.Health.Status}}, {{.State.Status}}, {{.Image}},
#                                            {{.Config.Image}}; the answer of call N is line N of state/seq.KIND.NAME
#                                            (the last line repeats), ERROR means rc 1, no file means no such container
#   docker images ...                        prints state/images
#   docker rmi -f ID                         exits with state/rmi.rc.ID (default 0)
#   docker container prune -f                prints a reclaimed-space line
#   docker compose ...                       logs APP_IMAGE and the .env and docker-compose.yml found in the working
#                                            directory at that moment; exits with state/compose.rc (default 0)
# Every call is logged to state/calls.log. Nothing here reaches a real docker.
make_fake_docker() {
  local dir="$1"
  mkdir -p "$dir/bin" "$dir/state"
  cat >"$dir/bin/docker" <<'FAKE'
#!/usr/bin/env bash
set -u
log() { printf '%s\n' "$*" >>"$FAKE_DIR/calls.log"; }
answer() {
  local key="$1" f n line
  f="$FAKE_DIR/seq.$key"
  [ -f "$f" ] || { echo "Error response from daemon: No such object: $key" >&2; return 1; }
  n=$(( $(cat "$FAKE_DIR/n.$key" 2>/dev/null || echo 0) + 1 ))
  echo "$n" >"$FAKE_DIR/n.$key"
  line="$(sed -n "${n}p" "$f")"
  [ -n "$line" ] || line="$(tail -n 1 "$f")"
  if [ "$line" = "ERROR" ]; then echo "Error response from daemon: No such object: $key" >&2; return 1; fi
  echo "$line"
}
case "${1:-}" in
  --version) echo "FAKE-DOCKER" ;;
  inspect)
    if [ "$#" -ne 4 ] || [ "$2" != "--format" ]; then echo "fake docker: bad inspect arguments: $*" >&2; exit 1; fi
    case "$3" in
      '{{.State.Health.Status}}') kind=health ;;
      '{{.State.Status}}') kind=status ;;
      '{{.Image}}') kind=image ;;
      '{{.Config.Image}}') kind=config ;;
      *) echo "fake docker: unknown inspect format: $3" >&2; exit 1 ;;
    esac
    log "inspect $kind $4"
    answer "$kind.$4"
    ;;
  images) log "images TZ=${TZ:-unset} $*"; cat "$FAKE_DIR/images" ;;
  rmi)
    if [ "$#" -ne 3 ] || [ "$2" != "-f" ]; then echo "fake docker: bad rmi arguments: $*" >&2; exit 125; fi
    log "rmi $3"
    exit "$(cat "$FAKE_DIR/rmi.rc.$3" 2>/dev/null || echo 0)"
    ;;
  container) log "container $*"; echo "Total reclaimed space: 0B" ;;
  compose)
    log "compose APP_IMAGE=${APP_IMAGE:-unset} $*"
    {
      echo "== compose call, APP_IMAGE=${APP_IMAGE:-unset}"
      echo "-- .env"; cat .env 2>/dev/null || echo "(missing)"
      echo "-- docker-compose.yml"; cat docker-compose.yml 2>/dev/null || echo "(missing)"
    } >>"$FAKE_DIR/compose-files.log"
    exit "$(cat "$FAKE_DIR/compose.rc" 2>/dev/null || echo 0)"
    ;;
  *) echo "fake docker: unsupported command: $*" >&2; exit 125 ;;
esac
FAKE
  chmod +x "$dir/bin/docker"
}
