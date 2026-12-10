#!/usr/bin/env bash
# Creates, edits and checks the age-encrypted deployment files. It never prints a secret and never takes one as a
# command line argument: values go through $EDITOR into a private temporary file.
#
# Usage:
#   scripts/ansible-secrets.sh edit [--file PATH] [--template PATH]
#   scripts/ansible-secrets.sh check [--file PATH]
#   scripts/ansible-secrets.sh encrypt IN OUT
#   scripts/ansible-secrets.sh recipients
#
# Defaults: --file infrastructure/ansible/secrets.yml.age, --template infrastructure/ansible/secrets.yml.example.
# The age identity comes from AGE_IDENTITY, else ~/.config/age/memocards.txt, else the chezmoi identity, else
# ~/.config/age/keys.txt. The recipients file comes from MEMOCARDS_AGE_RECIPIENTS, else
# infrastructure/ansible/age-recipients.txt.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANSIBLE_DIR="$ROOT/infrastructure/ansible"
DEFAULT_FILE="${MEMOCARDS_SECRETS_AGE:-$ANSIBLE_DIR/secrets.yml.age}"
DEFAULT_TEMPLATE="$ANSIBLE_DIR/secrets.yml.example"
RECIPIENTS="${MEMOCARDS_AGE_RECIPIENTS:-$ANSIBLE_DIR/age-recipients.txt}"

# shellcheck source=scripts/lib-age.sh
. "$ROOT/scripts/lib-age.sh"

REQUIRED=(
	secret_db_password
	secret_grafana_admin_password
	secret_duckdns_token
	secret_demo_admin_password
	secret_demo_user_password
	secret_test_user_password
)

usage() {
	sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
}

TRAP_DIR=""
TRAP_FILE=""
cleanup_trap() {
	if [ -n "${TRAP_DIR:-}" ]; then
		rm -rf -- "$TRAP_DIR"
	fi
	if [ -n "${TRAP_FILE:-}" ]; then
		rm -f -- "$TRAP_FILE"
	fi
}
trap cleanup_trap EXIT

# Validates a YAML file without printing its values. $1 is the file, $2 is "secrets" or "yaml".
validate_yaml() {
	local file="$1" mode="$2"
	python3 - "$file" "$mode" "${REQUIRED[@]}" <<'PY'
import sys

try:
    import yaml
except ImportError:
    print("error: PyYAML is required (it comes with ansible-core; install it with pip if missing)", file=sys.stderr)
    raise SystemExit(2)

path, mode, *required = sys.argv[1:]
try:
    with open(path, encoding="utf-8") as handle:
        data = yaml.safe_load(handle)
except OSError as error:
    print(f"error: cannot read {path}: {error}", file=sys.stderr)
    raise SystemExit(1)
except yaml.YAMLError as error:
    print(f"error: {path} is not valid YAML: {error}", file=sys.stderr)
    raise SystemExit(1)

if data is None:
    print(f"error: {path} is empty", file=sys.stderr)
    raise SystemExit(1)
if not isinstance(data, dict):
    print(f"error: {path} must contain a mapping of names to values", file=sys.stderr)
    raise SystemExit(1)

if mode == "secrets":
    missing = [key for key in required if key not in data]
    empty = [key for key in required if key in data and (data[key] is None or str(data[key]).strip() == "")]
    placeholders = [
        key
        for key, value in data.items()
        if isinstance(value, str)
        and any(marker in value.lower() for marker in ("your_", "changeme", "placeholder", "example_"))
    ]
    problems = []
    if missing:
        problems.append("missing: " + ", ".join(missing))
    if empty:
        problems.append("empty: " + ", ".join(empty))
    if placeholders:
        problems.append("placeholders: " + ", ".join(placeholders))
    if problems:
        print("error: " + path + ": " + "; ".join(problems), file=sys.stderr)
        raise SystemExit(1)
    print(f"ok: {len(required)} required secrets present in {path}")
else:
    print(f"ok: {path} is valid YAML")
PY
}

# Decrypts an age file to a private temporary file and prints its path. $1 is the age file.
decrypt_to_temp() {
	local file="$1"
	local identity
	identity="$(age_require_identity)"
	local work
	work="$(mktemp -d "${TMPDIR:-/tmp}/memocards-secrets.XXXXXX")"
	chmod 700 "$work"
	umask 077
	if ! age --decrypt --identity "$identity" --output "$work/plain" "$file"; then
		rm -rf -- "$work"
		age_die "cannot decrypt $file with $identity"
	fi
	printf '%s\n' "$work/plain"
}

cmd_edit() {
	local file="$DEFAULT_FILE" template="$DEFAULT_TEMPLATE"
	while [ "$#" -gt 0 ]; do
		case "$1" in
		--file)
			[ "$#" -ge 2 ] || age_die "--file needs a path"
			file="$2"; shift 2
			;;
		--template)
			[ "$#" -ge 2 ] || age_die "--template needs a path"
			template="$2"; shift 2
			;;
		*) age_die "unknown argument for edit: $1" ;;
		esac
	done
	age_require_age
	age_require_recipients "$RECIPIENTS"

	local work
	work="$(mktemp -d "${TMPDIR:-/tmp}/memocards-edit.XXXXXX")"
	chmod 700 "$work"
	umask 077
	TRAP_DIR="$work"
	local plain="$work/plain"
	if [ -f "$file" ]; then
		local identity
		identity="$(age_require_identity)"
		age --decrypt --identity "$identity" --output "$plain" "$file" ||
			age_die "cannot decrypt $file with $identity"
	else
		[ -r "$template" ] || age_die "no file at $file and no template at $template"
		cp "$template" "$plain"
		chmod 600 "$plain"
	fi

	local editor="${EDITOR:-vi}"
	# shellcheck disable=SC2086
	$editor "$plain" || age_die "editor exited with an error; $file is unchanged"

	local mode="yaml"
	case "$(basename "$file")" in secrets*) mode="secrets" ;; esac
	validate_yaml "$plain" "$mode"

	local output="$work/output.age"
	age --encrypt --recipients-file "$RECIPIENTS" --output "$output" "$plain"
	chmod 644 "$output"
	mv -- "$output" "$file"
	printf 'ok: updated %s\n' "$file"
}

cmd_check() {
	local file="$DEFAULT_FILE"
	while [ "$#" -gt 0 ]; do
		case "$1" in
		--file)
			[ "$#" -ge 2 ] || age_die "--file needs a path"
			file="$2"; shift 2
			;;
		*) age_die "unknown argument for check: $1" ;;
		esac
	done
	age_require_age
	[ -f "$file" ] || age_die "no age-encrypted file at $file; create it with: $0 edit --file $file"

	local plain
	plain="$(decrypt_to_temp "$file")"
	local work
	work="$(dirname "$plain")"
	TRAP_DIR="$work"

	# check is for the production secrets file; its name is not part of the contract, so a copy with a test name
	# still gets the secret rules.
	validate_yaml "$plain" secrets
}

cmd_encrypt() {
	[ "$#" -eq 2 ] || age_die "encrypt needs IN and OUT"
	local input="$1" output="$2"
	age_require_age
	age_require_recipients "$RECIPIENTS"
	[ -f "$input" ] || age_die "no file at $input"
	validate_yaml "$input" yaml

	local temp="${output}.tmp.$$"
	TRAP_FILE="$temp"
	age --encrypt --recipients-file "$RECIPIENTS" --output "$temp" "$input"
	chmod 644 "$temp"
	mv -- "$temp" "$output"
	TRAP_FILE=""
	printf 'ok: wrote %s\n' "$output"
}

cmd_recipients() {
	age_require_recipients "$RECIPIENTS"
	cat "$RECIPIENTS"
}

case "${1:-}" in
edit)
	shift
	cmd_edit "$@"
	;;
check)
	shift
	cmd_check "$@"
	;;
encrypt)
	shift
	cmd_encrypt "$@"
	;;
recipients)
	shift
	cmd_recipients "$@"
	;;
-h | --help | help | "") usage ;;
*) age_die "unknown command: $1 (use edit, check, encrypt or recipients)" ;;
esac
