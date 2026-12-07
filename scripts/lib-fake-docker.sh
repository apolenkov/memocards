# shellcheck shell=bash
# Sourced by the check scripts that run ansible tasks against a fake docker.
#
# make_fake_docker DIR  writes DIR/bin/docker and DIR/bin/df and creates DIR/state. The caller puts DIR/bin first in PATH
# for the ansible run only and exports FAKE_DIR=DIR/state. The fake understands exactly the commands the deploy tasks use
# and nothing else (any other command exits 125), so a task that passes shell syntax to docker as arguments fails here as
# it fails on a server:
#   docker --version                         prints FAKE-DOCKER, the gate of the test plays
#   docker info                              exits 0
#   docker inspect --format F NAME           F is one of {{.State.Health.Status}}, {{.State.Status}}, {{.Image}},
#                                            {{.Config.Image}} or the long status line of deploy.yml. The answer of call N
#                                            is line N of state/seq.KIND.NAME (the last line repeats), ERROR means rc 1, no
#                                            file means no such container. Words after the first name are answered like
#                                            docker does: rc 1 and an error for each, the first name still prints.
#   docker images ...                        prints state/images
#   docker rmi -f ID                         exits with state/rmi.rc.ID (default 0)
#   docker container prune -f                prints a reclaimed-space line
#   docker logs --tail N NAME                prints state/logs.NAME, or an error and rc 1 when there is no such file
#   docker exec NAME env                     prints state/env.NAME, or an error and rc 1 when there is no such file
#   docker exec NAME sh -c SCRIPT            exactly these five arguments: SCRIPT must arrive as one argument. Prints a
#                                            line and logs the number of arguments. Any other exec exits 125.
#   docker compose ...                       logs APP_IMAGE and the .env and docker-compose.yml found in the working
#                                            directory at that moment; exits with state/compose.rc (default 0)
#   df -BG PATH                              prints a table with 90G available
#   netstat                                  is not installed: "command not found", rc 127, as on a minimal server
#   ss -tlnp                                 prints a header and the lines of state/listen (none: only the header)
# Every call is logged to state/calls.log. Nothing here reaches a real docker.
make_fake_docker() {
  local dir="$1"
  mkdir -p "$dir/bin" "$dir/state"
  cat >"$dir/bin/df" <<'FAKE'
#!/usr/bin/env bash
printf 'Filesystem     1G-blocks  Used Available Use%% Mounted on\n/dev/fake           100G   10G       90G  10%% %s\n' "${2:-/}"
FAKE
  chmod +x "$dir/bin/df"
  cat >"$dir/bin/netstat" <<'FAKE'
#!/usr/bin/env bash
echo "netstat: command not found" >&2
exit 127
FAKE
  cat >"$dir/bin/ss" <<'FAKE'
#!/usr/bin/env bash
if [ "$*" != "-tlnp" ]; then echo "fake ss: unsupported arguments: $*" >&2; exit 1; fi
printf 'State  Recv-Q Send-Q Local Address:Port Peer Address:Port Process\n'
cat "$FAKE_DIR/listen" 2>/dev/null || true
FAKE
  chmod +x "$dir/bin/netstat" "$dir/bin/ss"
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
  info) log "info" ;;
  inspect)
    shift
    fmt="" names=()
    while [ "$#" -gt 0 ]; do
      case "$1" in
        --format) [ "$#" -ge 2 ] || { echo "fake docker: --format needs a value" >&2; exit 1; }; fmt="$2"; shift 2 ;;
        --format=*) fmt="${1#--format=}"; shift ;;
        -*) echo "fake docker: unsupported inspect option: $1" >&2; exit 1 ;;
        *) names+=("$1"); shift ;;
      esac
    done
    if [ -z "$fmt" ] || [ "${#names[@]}" -lt 1 ]; then echo "fake docker: inspect needs --format and a name" >&2; exit 1; fi
    case "$fmt" in
      '{{.State.Health.Status}}') kind=health ;;
      '{{.State.Status}}') kind=status ;;
      '{{.Image}}') kind=image ;;
      '{{.Config.Image}}') kind=config ;;
      'Status: {{.State.Status}}, Health: {{.State.Health.Status}}, ExitCode: {{.State.ExitCode}}, RestartCount: {{.RestartCount}}') kind=full ;;
      *) echo "fake docker: unknown inspect format: $fmt" >&2; exit 1 ;;
    esac
    log "inspect $kind ${names[0]}"
    rc=0
    answer "$kind.${names[0]}" || rc=1
    for extra in "${names[@]:1}"; do
      [ -n "$extra" ] || continue
      echo "Error: No such object: $extra" >&2
      rc=1
    done
    exit "$rc"
    ;;
  images) log "images TZ=${TZ:-unset} $*"; cat "$FAKE_DIR/images" ;;
  rmi)
    if [ "$#" -ne 3 ] || [ "$2" != "-f" ]; then echo "fake docker: bad rmi arguments: $*" >&2; exit 125; fi
    log "rmi $3"
    exit "$(cat "$FAKE_DIR/rmi.rc.$3" 2>/dev/null || echo 0)"
    ;;
  container) log "container $*"; echo "Total reclaimed space: 0B" ;;
  logs)
    log "logs $*"
    if [ "$#" -ne 4 ] || [ "$2" != "--tail" ]; then echo "fake docker: bad logs arguments: $*" >&2; exit 1; fi
    if [ ! -f "$FAKE_DIR/logs.$4" ]; then echo "Error: No such container: $4" >&2; exit 1; fi
    cat "$FAKE_DIR/logs.$4"
    ;;
  exec)
    log "$* [argc=$#]"
    if [ "$#" -eq 3 ] && [ "$3" = "env" ]; then
      if [ ! -f "$FAKE_DIR/env.$2" ]; then echo "Error: No such container: $2" >&2; exit 1; fi
      cat "$FAKE_DIR/env.$2"
    elif [ "$#" -eq 5 ] && [ "$3" = "sh" ] && [ "$4" = "-c" ]; then
      echo "fake sh -c output"
    else
      echo "fake docker: unsupported exec: $*" >&2; exit 125
    fi
    ;;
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
