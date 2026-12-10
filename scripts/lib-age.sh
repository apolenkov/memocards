# shellcheck shell=bash
# Shared helpers for the age-encrypted deployment files. Sourced by scripts/ansible-secrets.sh and
# scripts/ansible-playbook.sh. Nothing here prints a secret.

age_die() {
	printf '%s: %s\n' "${0##*/}" "$*" >&2
	exit 2
}

# Prints the age identity to use. AGE_IDENTITY wins even when it does not exist, so a typo fails closed instead of
# silently falling back to another key. Without it, the owner's private dotfiles key and the age default are tried.
age_identity() {
	if [ -n "${AGE_IDENTITY:-}" ]; then
		printf '%s\n' "$AGE_IDENTITY"
		return 0
	fi
	local candidate
	for candidate in \
		"$HOME/.config/age/memocards.txt" \
		"$HOME/.config/chezmoi/age-identity.txt" \
		"$HOME/.config/age/keys.txt"; do
		if [ -r "$candidate" ]; then
			printf '%s\n' "$candidate"
			return 0
		fi
	done
	return 1
}

age_require_identity() {
	local identity
	identity="$(age_identity)" || age_die "no age identity found; set AGE_IDENTITY or create ~/.config/age/memocards.txt"
	[ -r "$identity" ] || age_die "age identity is not readable: $identity"
	printf '%s\n' "$identity"
}

age_require_recipients() {
	local file="$1"
	[ -r "$file" ] || age_die "age recipients file is not readable: $file"
}

age_require_age() {
	command -v age >/dev/null 2>&1 || age_die "age is required (brew install age, or apt-get install age)"
}
