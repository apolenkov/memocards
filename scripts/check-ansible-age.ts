// Checks the age-encrypted deployment path without the real identity, the real secrets or a server.
//
// It generates a throwaway age key pair, encrypts dummy secrets, and runs the real scripts:
// scripts/ansible-secrets.sh (encrypt, check, edit) and scripts/ansible-playbook.sh (decrypt and run a playbook).
// It also proves that a placeholder, a missing key, a missing identity and a wrong identity fail closed, and that no
// dummy plaintext appears in the ciphertext or in the output.
//
// Usage: scripts/check-ansible-age.sh
// Needs: age, age-keygen, python3 with PyYAML, and ansible-core (found on PATH, or run through uvx or pipx).
import { createHash } from "node:crypto";
import {
  chmodSync,
  closeSync,
  copyFileSync,
  cpSync,
  mkdirSync,
  mkdtempSync,
  openSync,
  readFileSync,
  rmSync,
  writeFileSync,
} from "node:fs";
import { join } from "node:path";

import {
  commandExists,
  envOr,
  err,
  exit,
  onCleanup,
  out,
  readOr,
  ROOT,
  run,
  runMerged,
  tailToStderr,
} from "./lib-check.ts";

const PRIVATE_DIR_MODE = 0o700;
const PRIVATE_FILE_MODE = 0o600;
const EXECUTABLE_MODE = 0o755;
const TAIL_LINES = 10;
const AGE_KEYGEN = "age-keygen";
const TEST_PASSWORD = "test-db-password";
const CHANGED_PASSWORD = "changed-db-password";
const SECRETS_TOOL = join(ROOT, "scripts/ansible-secrets.sh");
const PLAY_TOOL = join(ROOT, "scripts/ansible-playbook.sh");
// What scripts/ansible-playbook.sh needs to run from a copy of the repository.
const PLAY_FILES = [
  "ansible-playbook.sh",
  "ansible-playbook.ts",
  "lib-age.ts",
  "lib-ansible.ts",
  "lib-check.ts",
  "lib-fake-docker.ts",
];

for (const tool of ["age", AGE_KEYGEN, "python3"]) {
  if (!commandExists(tool)) {
    err(`check-ansible-age: ${tool} is required`);
    exit(2);
  }
}

const WORK = mkdtempSync(`${envOr("TMPDIR", "/tmp")}/memocards-age-check.`);
chmodSync(WORK, PRIVATE_DIR_MODE);
onCleanup(() => {
  rmSync(WORK, { recursive: true, force: true });
});

const state = { checks: 0, failures: 0, rc: 0, out: "" };
function ok(name: string): void {
  state.checks++;
  out(`ok    ${name}`);
}
function bad(name: string): void {
  state.checks++;
  state.failures++;
  out(`FAIL  ${name}`);
}
function expectOk(name: string): void {
  if (state.rc === 0) {
    ok(name);
    return;
  }
  bad(`${name} (rc ${String(state.rc)})`);
  tailToStderr(state.out, TAIL_LINES);
}
const expectFail = (name: string): void => {
  if (state.rc !== 0) ok(name);
  else bad(`${name} (rc 0, expected a failure)`);
};
const expectText = (name: string, text: string): void => {
  if (state.out.includes(text)) ok(name);
  else bad(`${name} (no "${text}" in the output)`);
};
const expectNoText = (name: string, text: string): void => {
  if (state.out.includes(text)) bad(`${name} (found "${text}")`);
  else ok(name);
};
const expectNoTextInFile = (name: string, text: string, file: string): void => {
  if (readOr(file).includes(text)) bad(`${name} (found "${text}" in ${file})`);
  else ok(name);
};
const sha256 = (file: string): string =>
  createHash("sha256").update(readFileSync(file)).digest("hex");

/** OUT="$(VARS... COMMAND 2>&1)" || RC=$? */
async function tool(vars: Record<string, string>, command: string[]): Promise<void> {
  const result = await runMerged(command, { env: { ...process.env, ...vars } });
  state.rc = result.rc;
  state.out = result.out;
}
function closeIfOpen(fd: number | undefined): void {
  if (fd !== undefined) closeSync(fd);
}
/** A command that must succeed, with stdout and stderr sent to files or inherited; set -e ends the script otherwise. */
async function must(command: string[], stdout?: string, stderr?: string): Promise<void> {
  const fds = [stdout, stderr].map((file) =>
    file === undefined ? undefined : openSync(file, "w"),
  );
  try {
    const rc = await run(command, { stdio: ["inherit", fds[0] ?? "inherit", fds[1] ?? "inherit"] });
    if (rc !== 0) exit(rc);
  } finally {
    for (const fd of fds) closeIfOpen(fd);
  }
}
/** age-keygen -o KEY 2>LOG; chmod 600 KEY; age-keygen -y KEY >RECIPIENTS (when asked) */
async function keyPair(key: string, log: string, recipients?: string): Promise<void> {
  await must([AGE_KEYGEN, "-o", key], undefined, log);
  chmodSync(key, PRIVATE_FILE_MODE);
  if (recipients) await must([AGE_KEYGEN, "-y", key], recipients);
}

const w = (name: string) => join(WORK, name);
const KEY = w("key.txt");
const RECIPIENTS = w("recipients.txt");
const secretsAge = w("secrets.yml.age");
const badEditor = w("editor-bad.sh");
const goodEditor = w("editor-good.sh");
const both = { AGE_IDENTITY: KEY, MEMOCARDS_AGE_RECIPIENTS: RECIPIENTS };
const SECRETS_YAML = `secret_github_token: ""
secret_db_password: ${TEST_PASSWORD}
secret_grafana_admin_password: test-grafana-password
secret_duckdns_token: test-duckdns-token
secret_demo_admin_password: test-demo-admin-password
secret_demo_user_password: test-demo-user-password
secret_test_user_password: test-user-password
`;

// A throwaway identity; the public key goes into a throwaway recipients file.
await keyPair(KEY, w("keygen.log"), RECIPIENTS);
writeFileSync(w("secrets.yml"), SECRETS_YAML);

await tool(both, [SECRETS_TOOL, "encrypt", w("secrets.yml"), secretsAge]);
expectOk("encrypt writes an age file");
expectNoText("encrypt does not print a value", TEST_PASSWORD);
expectNoTextInFile("the ciphertext has no plaintext", TEST_PASSWORD, secretsAge);

await tool({ AGE_IDENTITY: KEY }, [SECRETS_TOOL, "check", "--file", secretsAge]);
expectOk("check accepts the valid file");
expectText("check reports the number of required keys", "ok: 6 required secrets present");
expectNoText("check does not print a value", TEST_PASSWORD);

// A placeholder from the example must fail, and the verdict names the key, not the value.
await tool(both, [
  SECRETS_TOOL,
  "encrypt",
  join(ROOT, "infrastructure/ansible/secrets.yml.example"),
  w("placeholder.age"),
]);
expectOk("the example can be encrypted for the test");
await tool({ AGE_IDENTITY: KEY }, [SECRETS_TOOL, "check", "--file", w("placeholder.age")]);
expectFail("check rejects placeholders");
expectText("the placeholder verdict names the keys", "placeholders:");
expectNoText("the placeholder verdict does not print a value", "your_secure_db_password_here");

// A missing required key must fail.
writeFileSync(
  w("missing.yml"),
  SECRETS_YAML.split("\n")
    .filter((line) => !line.startsWith("secret_db_password:"))
    .join("\n"),
);
await tool(both, [SECRETS_TOOL, "encrypt", w("missing.yml"), w("missing.age")]);
expectOk("the file without one key can be encrypted for the test");
await tool({ AGE_IDENTITY: KEY }, [SECRETS_TOOL, "check", "--file", w("missing.age")]);
expectFail("check rejects a missing required key");
expectText("the verdict names the missing key", "missing: secret_db_password");

// A broken edit leaves the previous file untouched.
writeFileSync(badEditor, "#!/usr/bin/env bash\nprintf ': broken: [\\n' >\"$1\"\n");
chmodSync(badEditor, EXECUTABLE_MODE);
const before = sha256(secretsAge);
await tool({ EDITOR: badEditor, ...both }, [SECRETS_TOOL, "edit", "--file", secretsAge]);
expectFail("a broken edit fails");
if (before === sha256(secretsAge)) ok("a broken edit leaves the encrypted file unchanged");
else bad("a broken edit changed the encrypted file");

// A valid edit replaces the file and keeps the new value usable.
writeFileSync(
  goodEditor,
  `#!/usr/bin/env bash
cat >"$1" <<'YAML'
${SECRETS_YAML.replace(TEST_PASSWORD, CHANGED_PASSWORD)}YAML
`,
);
chmodSync(goodEditor, EXECUTABLE_MODE);
await tool({ EDITOR: goodEditor, ...both }, [SECRETS_TOOL, "edit", "--file", secretsAge]);
expectOk("a valid edit succeeds");
expectNoText("a valid edit does not print a value", CHANGED_PASSWORD);
await tool({ AGE_IDENTITY: KEY }, [SECRETS_TOOL, "check", "--file", secretsAge]);
expectOk("the edited file passes check");

// The wrapper decrypts the secrets and a real ansible-playbook run sees them.
const HOSTS_INI =
  "[vps]\nlocalhost ansible_connection=local ansible_python_interpreter=auto_silent\n";
writeFileSync(w("hosts.ini"), HOSTS_INI);
writeFileSync(
  w("play.yml"),
  `---
- name: The wrapper passes the decrypted secret
  hosts: vps
  gather_facts: false
  tasks:
    - name: Assert the secret is loaded
      ansible.builtin.assert:
        that:
          - secret_db_password == "${CHANGED_PASSWORD}"
        fail_msg: "the wrapper did not load the decrypted secret"
`,
);
const plainRun = {
  AGE_IDENTITY: KEY,
  MEMOCARDS_SECRETS_AGE: secretsAge,
  MEMOCARDS_INVENTORY: w("hosts.ini"),
};
await tool(plainRun, [PLAY_TOOL, w("play.yml")]);
expectOk("the wrapper runs ansible-playbook with the decrypted secret");
expectNoText("the wrapper output has no secret", CHANGED_PASSWORD);

// The inventory can be age-encrypted too; the wrapper copies group_vars next to the decrypted copy.
writeFileSync(
  w("hosts.yml"),
  `all:
  children:
    vps:
      hosts:
        localhost:
          ansible_connection: local
          ansible_python_interpreter: auto_silent
`,
);
await tool(both, [SECRETS_TOOL, "encrypt", w("hosts.yml"), w("hosts.yml.age")]);
expectOk("the inventory can be encrypted");
await tool(
  {
    AGE_IDENTITY: KEY,
    MEMOCARDS_SECRETS_AGE: secretsAge,
    MEMOCARDS_INVENTORY_AGE: w("hosts.yml.age"),
  },
  [PLAY_TOOL, w("play.yml")],
);
expectOk("the wrapper decrypts an age inventory");
expectNoText("the age-inventory output has no secret", CHANGED_PASSWORD);

// An explicit plain inventory must win over the default age inventory next to the real scripts. Otherwise, once the
// owner adds the tracked inventory/hosts.yml.age, this check would pick it instead of the throwaway hosts.ini and try to
// decrypt it with the one-time key. The copy below has that default file, encrypted for a key the wrapper does not use.
await keyPair(w("default-key.txt"), "/dev/null", w("default-recipients.txt"));
await tool(
  { AGE_IDENTITY: w("default-key.txt"), MEMOCARDS_AGE_RECIPIENTS: w("default-recipients.txt") },
  [SECRETS_TOOL, "encrypt", w("hosts.yml"), w("default-hosts.yml.age")],
);
expectOk("the default inventory can be encrypted for another key");
const COPY = w("copy");
mkdirSync(join(COPY, "scripts"), { recursive: true });
mkdirSync(join(COPY, "infrastructure/ansible/inventory"), { recursive: true });
for (const name of PLAY_FILES)
  copyFileSync(join(ROOT, "scripts", name), join(COPY, "scripts", name));
copyFileSync(
  join(ROOT, "infrastructure/ansible/ansible.cfg"),
  join(COPY, "infrastructure/ansible/ansible.cfg"),
);
cpSync(
  join(ROOT, "infrastructure/ansible/inventory/group_vars"),
  join(COPY, "infrastructure/ansible/inventory/group_vars"),
  { recursive: true },
);
copyFileSync(
  w("default-hosts.yml.age"),
  join(COPY, "infrastructure/ansible/inventory/hosts.yml.age"),
);
writeFileSync(w("hosts-plain.ini"), HOSTS_INI);
await tool(
  {
    AGE_IDENTITY: KEY,
    MEMOCARDS_SECRETS_AGE: secretsAge,
    MEMOCARDS_INVENTORY: w("hosts-plain.ini"),
  },
  [join(COPY, "scripts/ansible-playbook.sh"), w("play.yml")],
);
expectOk("an explicit plain inventory wins over the default age inventory");
expectNoText("the default age inventory is not decrypted", "cannot decrypt");
expectNoText("the explicit-inventory output has no secret", CHANGED_PASSWORD);

// A missing identity fails before ansible-playbook starts.
await tool({ ...plainRun, AGE_IDENTITY: w("no-such-key.txt") }, [PLAY_TOOL, w("play.yml")]);
expectFail("a missing identity fails");
expectText("the missing identity is named", "age identity is not readable");
expectNoText("the missing identity output has no secret", CHANGED_PASSWORD);

// A wrong identity cannot decrypt the file.
await keyPair(w("other-key.txt"), "/dev/null");
await tool({ ...plainRun, AGE_IDENTITY: w("other-key.txt") }, [PLAY_TOOL, w("play.yml")]);
expectFail("a wrong identity fails");
expectText("the wrong identity names the file", "cannot decrypt");
expectNoText("the wrong identity output has no secret", CHANGED_PASSWORD);

if (state.failures !== 0) {
  err(`check-ansible-age: ${String(state.failures)} of ${String(state.checks)} check(s) failed`);
  exit(1);
}
out(`check-ansible-age: all ${String(state.checks)} checks passed`);
exit(0);
