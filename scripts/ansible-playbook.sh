#!/usr/bin/env bash
# Runs any Ansible playbook with the age-encrypted production secrets and inventory.
#
# Usage:
#   scripts/ansible-playbook.sh PLAYBOOK [ansible-playbook arguments...]
#
# PLAYBOOK may be a path, playbooks/deploy.yml, or just deploy.yml (resolved under infrastructure/ansible).
# The wrapper:
#   1. finds a readable age identity (AGE_IDENTITY, ~/.config/age/memocards.txt, the chezmoi identity, or
#      ~/.config/age/keys.txt);
#   2. decrypts infrastructure/ansible/secrets.yml.age and, when present, inventory/hosts.yml.age into a private
#      temporary directory;
#   3. runs ansible-playbook with -e @secrets and -i inventory from infrastructure/ansible;
#   4. removes the temporary directory on exit and on a signal.
#
# Environment overrides, used by the check script:
#   MEMOCARDS_SECRETS_AGE, MEMOCARDS_INVENTORY_AGE, MEMOCARDS_INVENTORY, AGE_IDENTITY.
# An explicit inventory override wins over the default of the other kind: MEMOCARDS_INVENTORY_AGE over the plain
# file, MEMOCARDS_INVENTORY over the default age file. The check script relies on that when a real hosts.yml.age sits
# next to its throwaway plain inventory.
#
# Do not pass -vvv or --diff with real secrets: Ansible prints extra vars at that verbosity and the rendered .env in a
# diff.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANSIBLE_DIR="$ROOT/infrastructure/ansible"
SECRETS="${MEMOCARDS_SECRETS_AGE:-$ANSIBLE_DIR/secrets.yml.age}"
if [ -n "${MEMOCARDS_INVENTORY_AGE:-}" ]; then
	INVENTORY_AGE="$MEMOCARDS_INVENTORY_AGE"
	INVENTORY_PLAIN=""
elif [ -n "${MEMOCARDS_INVENTORY:-}" ]; then
	INVENTORY_AGE=""
	INVENTORY_PLAIN="$MEMOCARDS_INVENTORY"
else
	INVENTORY_AGE="$ANSIBLE_DIR/inventory/hosts.yml.age"
	INVENTORY_PLAIN="$ANSIBLE_DIR/inventory/hosts.yml"
fi

# shellcheck source=scripts/lib-age.sh
. "$ROOT/scripts/lib-age.sh"
# shellcheck source=scripts/lib-ansible.sh
. "$ROOT/scripts/lib-ansible.sh"

usage() {
	sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'
}

[ "$#" -ge 1 ] || {
	usage; exit 2
}
PLAYBOOK="$1"
shift

case "$PLAYBOOK" in
/*) ;;
*)
	if [ -f "$PLAYBOOK" ]; then
		PLAYBOOK="$(cd "$(dirname "$PLAYBOOK")" && pwd)/$(basename "$PLAYBOOK")"
	elif [ -f "$ANSIBLE_DIR/$PLAYBOOK" ]; then
		PLAYBOOK="$ANSIBLE_DIR/$PLAYBOOK"
	elif [ -f "$ANSIBLE_DIR/playbooks/$PLAYBOOK" ]; then
		PLAYBOOK="$ANSIBLE_DIR/playbooks/$PLAYBOOK"
	else
		age_die "no playbook at $PLAYBOOK, $ANSIBLE_DIR/$PLAYBOOK or $ANSIBLE_DIR/playbooks/$PLAYBOOK"
	fi
	;;
esac

age_require_age
identity="$(age_require_identity)"
[ -r "$SECRETS" ] || age_die "no age-encrypted secrets at $SECRETS; create it with scripts/ansible-secrets.sh edit (see infrastructure/ansible/README.md)"

inventory=""
inventory_temp=""
if [ -r "$INVENTORY_AGE" ]; then
	inventory_temp="age"
elif [ -r "$INVENTORY_PLAIN" ]; then
	inventory="$INVENTORY_PLAIN"
else
	age_die "no inventory at ${INVENTORY_AGE:-<unset>} or ${INVENTORY_PLAIN:-<unset>}; create the age inventory from inventory/hosts.yml.example"
fi

for argument in "$@"; do
	case "$argument" in
	-vvv | -vvvv* | --diff | -D)
		printf 'warning: %s can print decrypted values; do not use it with real secrets\n' "$argument" >&2
		;;
	esac
done

WORK="$(mktemp -d "${TMPDIR:-/tmp}/memocards-ansible.XXXXXX")"
chmod 700 "$WORK"
umask 077
cleanup() {
	trap - EXIT HUP INT TERM
	if [ -d "$WORK" ]; then
		if command -v shred >/dev/null 2>&1; then
			find "$WORK" -type f -exec shred -u {} + 2>/dev/null || true
		fi
		rm -rf -- "$WORK"
	fi
}
trap cleanup EXIT
trap 'exit 130' HUP INT TERM

if ! age --decrypt --identity "$identity" --output "$WORK/secrets.yml" "$SECRETS"; then
	age_die "cannot decrypt $SECRETS with $identity"
fi

if [ "$inventory_temp" = "age" ]; then
	# Ansible loads group_vars from the directory next to the inventory file. The decrypted inventory lives in a
	# temporary directory, so its group_vars must travel with it; otherwise app_deploy_path, domain and the image
	# variables would disappear.
	mkdir -p "$WORK/inventory"
	cp -R "$ANSIBLE_DIR/inventory/group_vars" "$WORK/inventory/group_vars"
	if ! age --decrypt --identity "$identity" --output "$WORK/inventory/hosts.yml" "$INVENTORY_AGE"; then
		age_die "cannot decrypt $INVENTORY_AGE with $identity"
	fi
	inventory="$WORK/inventory/hosts.yml"
fi

find_ansible "ansible-playbook"

export ANSIBLE_CONFIG="$ANSIBLE_DIR/ansible.cfg"
cd "$ANSIBLE_DIR"
"${ANSIBLE_PLAYBOOK[@]}" -i "$inventory" -e "@$WORK/secrets.yml" "$PLAYBOOK" "$@"
