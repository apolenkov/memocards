#!/usr/bin/env bash
# Checks the age-encrypted deployment path without the real identity, the real secrets or a server.
#
# It generates a throwaway age key pair, encrypts dummy secrets, and runs the real scripts:
# scripts/ansible-secrets.sh (encrypt, check, edit) and scripts/ansible-playbook.sh (decrypt and run a playbook).
# It also proves that a placeholder, a missing key, a missing identity and a wrong identity fail closed, and that no
# dummy plaintext appears in the ciphertext or in the output.
#
# Usage: scripts/check-ansible-age.sh
# Needs: age, age-keygen, python3 with PyYAML, and ansible-core (found on PATH, or run through uvx or pipx).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SECRETS_TOOL="$ROOT/scripts/ansible-secrets.sh"
PLAY_TOOL="$ROOT/scripts/ansible-playbook.sh"

for tool in age age-keygen python3; do
	command -v "$tool" >/dev/null 2>&1 || {
		echo "check-ansible-age: $tool is required" >&2; exit 2
	}
done

WORK="$(mktemp -d "${TMPDIR:-/tmp}/memocards-age-check.XXXXXX")"
chmod 700 "$WORK"
cleanup() { rm -rf -- "$WORK"; }
trap cleanup EXIT

checks=0
failures=0
ok() {
	checks=$((checks + 1))
	printf 'ok    %s\n' "$1"
}
bad() {
	checks=$((checks + 1))
	failures=$((failures + 1))
	printf 'FAIL  %s\n' "$1"
}
expect_ok() { if [ "$RC" -eq 0 ]; then ok "$1"; else
	bad "$1 (rc $RC)"
	printf '%s\n' "$OUT" | tail -10 >&2
fi; }
expect_fail() { if [ "$RC" -ne 0 ]; then ok "$1"; else bad "$1 (rc 0, expected a failure)"; fi; }
expect_text() { if grep -qF -- "$2" <<<"$OUT"; then ok "$1"; else bad "$1 (no \"$2\" in the output)"; fi; }
expect_no_text() { if grep -qF -- "$2" <<<"$OUT"; then bad "$1 (found \"$2\")"; else ok "$1"; fi; }
expect_no_text_in_file() { if grep -qF -- "$2" "$3"; then bad "$1 (found \"$2\" in $3)"; else ok "$1"; fi; }
sha256() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | awk '{print $1}'; else shasum -a 256 "$1" | awk '{print $1}'; fi; }

# A throwaway identity; the public key goes into a throwaway recipients file.
age-keygen -o "$WORK/key.txt" 2>"$WORK/keygen.log"
chmod 600 "$WORK/key.txt"
age-keygen -y "$WORK/key.txt" >"$WORK/recipients.txt"

cat >"$WORK/secrets.yml" <<'YAML'
secret_github_token: ""
secret_db_password: test-db-password
secret_grafana_admin_password: test-grafana-password
secret_duckdns_token: test-duckdns-token
secret_demo_admin_password: test-demo-admin-password
secret_demo_user_password: test-demo-user-password
secret_test_user_password: test-user-password
YAML

RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_AGE_RECIPIENTS="$WORK/recipients.txt" \
	"$SECRETS_TOOL" encrypt "$WORK/secrets.yml" "$WORK/secrets.yml.age" 2>&1)" || RC=$?
expect_ok "encrypt writes an age file"
expect_no_text "encrypt does not print a value" "test-db-password"
expect_no_text_in_file "the ciphertext has no plaintext" "test-db-password" "$WORK/secrets.yml.age"

RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" "$SECRETS_TOOL" check --file "$WORK/secrets.yml.age" 2>&1)" || RC=$?
expect_ok "check accepts the valid file"
expect_text "check reports the number of required keys" "ok: 6 required secrets present"
expect_no_text "check does not print a value" "test-db-password"

# A placeholder from the example must fail, and the verdict names the key, not the value.
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_AGE_RECIPIENTS="$WORK/recipients.txt" \
	"$SECRETS_TOOL" encrypt "$ROOT/infrastructure/ansible/secrets.yml.example" "$WORK/placeholder.age" 2>&1)" || RC=$?
expect_ok "the example can be encrypted for the test"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" "$SECRETS_TOOL" check --file "$WORK/placeholder.age" 2>&1)" || RC=$?
expect_fail "check rejects placeholders"
expect_text "the placeholder verdict names the keys" "placeholders:"
expect_no_text "the placeholder verdict does not print a value" "your_secure_db_password_here"

# A missing required key must fail.
grep -v '^secret_db_password:' "$WORK/secrets.yml" >"$WORK/missing.yml"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_AGE_RECIPIENTS="$WORK/recipients.txt" \
	"$SECRETS_TOOL" encrypt "$WORK/missing.yml" "$WORK/missing.age" 2>&1)" || RC=$?
expect_ok "the file without one key can be encrypted for the test"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" "$SECRETS_TOOL" check --file "$WORK/missing.age" 2>&1)" || RC=$?
expect_fail "check rejects a missing required key"
expect_text "the verdict names the missing key" "missing: secret_db_password"

# A broken edit leaves the previous file untouched.
cat >"$WORK/editor-bad.sh" <<'SH'
#!/usr/bin/env bash
printf ': broken: [\n' >"$1"
SH
chmod +x "$WORK/editor-bad.sh"
before="$(sha256 "$WORK/secrets.yml.age")"
RC=0 OUT=""
OUT="$(EDITOR="$WORK/editor-bad.sh" AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_AGE_RECIPIENTS="$WORK/recipients.txt" \
	"$SECRETS_TOOL" edit --file "$WORK/secrets.yml.age" 2>&1)" || RC=$?
expect_fail "a broken edit fails"
after="$(sha256 "$WORK/secrets.yml.age")"
if [ "$before" = "$after" ]; then ok "a broken edit leaves the encrypted file unchanged"; else bad "a broken edit changed the encrypted file"; fi

# A valid edit replaces the file and keeps the new value usable.
cat >"$WORK/editor-good.sh" <<'SH'
#!/usr/bin/env bash
cat >"$1" <<'YAML'
secret_github_token: ""
secret_db_password: changed-db-password
secret_grafana_admin_password: test-grafana-password
secret_duckdns_token: test-duckdns-token
secret_demo_admin_password: test-demo-admin-password
secret_demo_user_password: test-demo-user-password
secret_test_user_password: test-user-password
YAML
SH
chmod +x "$WORK/editor-good.sh"
RC=0 OUT=""
OUT="$(EDITOR="$WORK/editor-good.sh" AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_AGE_RECIPIENTS="$WORK/recipients.txt" \
	"$SECRETS_TOOL" edit --file "$WORK/secrets.yml.age" 2>&1)" || RC=$?
expect_ok "a valid edit succeeds"
expect_no_text "a valid edit does not print a value" "changed-db-password"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" "$SECRETS_TOOL" check --file "$WORK/secrets.yml.age" 2>&1)" || RC=$?
expect_ok "the edited file passes check"

# The wrapper decrypts the secrets and a real ansible-playbook run sees them.
printf '[vps]\nlocalhost ansible_connection=local ansible_python_interpreter=auto_silent\n' >"$WORK/hosts.ini"
cat >"$WORK/play.yml" <<'YAML'
---
- name: The wrapper passes the decrypted secret
  hosts: vps
  gather_facts: false
  tasks:
    - name: Assert the secret is loaded
      ansible.builtin.assert:
        that:
          - secret_db_password == "changed-db-password"
        fail_msg: "the wrapper did not load the decrypted secret"
YAML
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_SECRETS_AGE="$WORK/secrets.yml.age" MEMOCARDS_INVENTORY="$WORK/hosts.ini" \
	"$PLAY_TOOL" "$WORK/play.yml" 2>&1)" || RC=$?
expect_ok "the wrapper runs ansible-playbook with the decrypted secret"
expect_no_text "the wrapper output has no secret" "changed-db-password"

# The inventory can be age-encrypted too; the wrapper copies group_vars next to the decrypted copy.
cat >"$WORK/hosts.yml" <<'YAML'
all:
  children:
    vps:
      hosts:
        localhost:
          ansible_connection: local
          ansible_python_interpreter: auto_silent
YAML
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_AGE_RECIPIENTS="$WORK/recipients.txt" \
	"$SECRETS_TOOL" encrypt "$WORK/hosts.yml" "$WORK/hosts.yml.age" 2>&1)" || RC=$?
expect_ok "the inventory can be encrypted"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_SECRETS_AGE="$WORK/secrets.yml.age" \
	MEMOCARDS_INVENTORY_AGE="$WORK/hosts.yml.age" "$PLAY_TOOL" "$WORK/play.yml" 2>&1)" || RC=$?
expect_ok "the wrapper decrypts an age inventory"
expect_no_text "the age-inventory output has no secret" "changed-db-password"

# An explicit plain inventory must win over the default age inventory next to the real scripts. Otherwise, once the
# owner adds the tracked inventory/hosts.yml.age, this check would pick it instead of the throwaway hosts.ini and try to
# decrypt it with the one-time key. The copy below has that default file, encrypted for a key the wrapper does not use.
age-keygen -o "$WORK/default-key.txt" 2>/dev/null
chmod 600 "$WORK/default-key.txt"
age-keygen -y "$WORK/default-key.txt" >"$WORK/default-recipients.txt"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/default-key.txt" MEMOCARDS_AGE_RECIPIENTS="$WORK/default-recipients.txt" \
	"$SECRETS_TOOL" encrypt "$WORK/hosts.yml" "$WORK/default-hosts.yml.age" 2>&1)" || RC=$?
expect_ok "the default inventory can be encrypted for another key"
COPY="$WORK/copy"
mkdir -p "$COPY/scripts" "$COPY/infrastructure/ansible/inventory"
cp "$ROOT/scripts/ansible-playbook.sh" "$ROOT/scripts/lib-age.sh" "$ROOT/scripts/lib-ansible.sh" "$COPY/scripts/"
cp "$ROOT/infrastructure/ansible/ansible.cfg" "$COPY/infrastructure/ansible/"
cp -R "$ROOT/infrastructure/ansible/inventory/group_vars" "$COPY/infrastructure/ansible/inventory/group_vars"
cp "$WORK/default-hosts.yml.age" "$COPY/infrastructure/ansible/inventory/hosts.yml.age"
printf '[vps]\nlocalhost ansible_connection=local ansible_python_interpreter=auto_silent\n' >"$WORK/hosts-plain.ini"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/key.txt" MEMOCARDS_SECRETS_AGE="$WORK/secrets.yml.age" MEMOCARDS_INVENTORY="$WORK/hosts-plain.ini" \
	"$COPY/scripts/ansible-playbook.sh" "$WORK/play.yml" 2>&1)" || RC=$?
expect_ok "an explicit plain inventory wins over the default age inventory"
expect_no_text "the default age inventory is not decrypted" "cannot decrypt"
expect_no_text "the explicit-inventory output has no secret" "changed-db-password"

# A missing identity fails before ansible-playbook starts.
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/no-such-key.txt" MEMOCARDS_SECRETS_AGE="$WORK/secrets.yml.age" MEMOCARDS_INVENTORY="$WORK/hosts.ini" \
	"$PLAY_TOOL" "$WORK/play.yml" 2>&1)" || RC=$?
expect_fail "a missing identity fails"
expect_text "the missing identity is named" "age identity is not readable"
expect_no_text "the missing identity output has no secret" "changed-db-password"

# A wrong identity cannot decrypt the file.
age-keygen -o "$WORK/other-key.txt" 2>/dev/null
chmod 600 "$WORK/other-key.txt"
RC=0 OUT=""
OUT="$(AGE_IDENTITY="$WORK/other-key.txt" MEMOCARDS_SECRETS_AGE="$WORK/secrets.yml.age" MEMOCARDS_INVENTORY="$WORK/hosts.ini" \
	"$PLAY_TOOL" "$WORK/play.yml" 2>&1)" || RC=$?
expect_fail "a wrong identity fails"
expect_text "the wrong identity names the file" "cannot decrypt"
expect_no_text "the wrong identity output has no secret" "changed-db-password"

if [ "$failures" -ne 0 ]; then
	echo "check-ansible-age: $failures of $checks check(s) failed" >&2
	exit 1
fi
echo "check-ansible-age: all $checks checks passed"
