// Runs any Ansible playbook with the age-encrypted production secrets and inventory; see USAGE below.
//
// The decrypted files live in a private temporary directory (mode 0700, files 0600 under umask 077) that is shredded,
// when shred exists, and removed on exit and on HUP, INT or TERM. On a signal the script waits until the running command
// has ended and exits with 130. Nothing here prints a secret.
import { spawnSync } from "node:child_process";
import { chmodSync, cpSync, mkdirSync, mkdtempSync, readdirSync, rmSync, statSync } from "node:fs";
import { dirname, join, resolve } from "node:path";

import { ageDie, ageRequireAge, ageRequireIdentity, setProgram } from "../lib/age.ts";
import { findAnsible } from "../lib/ansible.ts";
import {
  commandExists,
  envOr,
  err,
  exit,
  isFile,
  isReadable,
  nonEmptyOr,
  onCleanup,
  out,
  ROOT,
  run,
  setSignalExit,
} from "../lib/check.ts";
import { enterCallerFolder } from "../lib/npm.ts";

const PRIVATE_DIR_MODE = 0o700;
const PRIVATE_UMASK = 0o077;
const SIGNAL_EXIT_CODE = 130;
const GROUP_VARS_DIR = "inventory/group_vars";
const INVENTORY_HOSTS = "inventory/hosts.yml";
const INVENTORY_HOSTS_AGE = "inventory/hosts.yml.age";
const COMMAND = "ansible:playbook";
/**
 * The long options of ansible-playbook. Without them a trial run becomes a deploy, or a deploy takes "latest". Missing
 * here: --help, --version and --verbose, which npm answers or takes as its own log level.
 */
const PLAYBOOK_OPTIONS = [
  ...["check", "diff", "extra-vars", "flush-cache", "force-handlers", "forks", "module-path"],
  ...["limit", "list-hosts", "list-tags", "list-tasks", "skip-tags", "tags"],
  ...["start-at-task", "step", "syntax-check"],
  ...["inventory", "inventory-file", "connection", "timeout", "user", "private-key", "key-file"],
  ...["scp-extra-args", "sftp-extra-args", "ssh-common-args", "ssh-extra-args"],
  ...["become", "become-method", "become-user", "become-pass-file", "become-password-file"],
  ...["ask-become-pass", "ask-pass", "conn-pass-file", "connection-password-file"],
  ...["ask-vault-pass", "ask-vault-password", "vault-id", "vault-pass-file", "vault-password-file"],
];

const USAGE = `Runs any Ansible playbook with the age-encrypted production secrets and inventory.

Usage:
  npm run ansible:playbook -- PLAYBOOK [ansible-playbook arguments...]

The -- is required: without it npm keeps the options for itself. The wrapper then refuses the long options of
ansible-playbook, but it cannot see the short ones: without -- a lost -C turns a trial run into a real one, a lost
-e app_version=TAG deploys the default version, and -l and -t lose their meaning too.
PLAYBOOK may be a path, playbooks/deploy.yml, or just deploy.yml (resolved under infrastructure/ansible).
The wrapper:
  1. finds a readable age identity (AGE_IDENTITY, ~/.config/age/memocards.txt, the chezmoi identity, or
     ~/.config/age/keys.txt);
  2. decrypts infrastructure/ansible/secrets.yml.age and, when present, inventory/hosts.yml.age into a private
     temporary directory;
  3. runs ansible-playbook with -e @secrets and -i inventory from infrastructure/ansible;
  4. removes the temporary directory on exit and on a signal.

Environment overrides, used by the check script:
  MEMOCARDS_SECRETS_AGE, MEMOCARDS_INVENTORY_AGE, MEMOCARDS_INVENTORY, AGE_IDENTITY.
An explicit inventory override wins over the default of the other kind: MEMOCARDS_INVENTORY_AGE over the plain
file, MEMOCARDS_INVENTORY over the default age file. The check script relies on that when a real hosts.yml.age sits
next to its throwaway plain inventory.`;

interface InventoryPaths {
  age: string;
  plain: string;
}

interface InventoryChoice {
  useAge: boolean;
  path: string;
}

function resolveInventoryPaths(): InventoryPaths {
  const ageOverride = process.env.MEMOCARDS_INVENTORY_AGE;
  const plainOverride = process.env.MEMOCARDS_INVENTORY;
  if (ageOverride !== undefined && ageOverride !== "") {
    return { age: ageOverride, plain: "" };
  }
  if (plainOverride !== undefined && plainOverride !== "") {
    return { age: "", plain: plainOverride };
  }
  return {
    age: join(ANSIBLE_DIR, INVENTORY_HOSTS_AGE),
    plain: join(ANSIBLE_DIR, INVENTORY_HOSTS),
  };
}

function chooseInventory(paths: InventoryPaths): InventoryChoice {
  if (isReadable(paths.age)) return { useAge: true, path: paths.age };
  if (isReadable(paths.plain)) return { useAge: false, path: paths.plain };
  ageDie(
    `no inventory at ${nonEmptyOr(paths.age, "<unset>")} or ${nonEmptyOr(paths.plain, "<unset>")}; create the age inventory from inventory/hosts.yml.example`,
  );
}

/** The directory and every directory and file below it. */
function entriesBelow(dir: string): string[] {
  return [
    dir,
    ...readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
      const path = join(dir, entry.name);
      return entry.isDirectory() ? entriesBelow(path) : [path];
    }),
  ];
}

function childFile(entry: { isDirectory(): boolean; isFile(): boolean }, path: string): string[] {
  if (entry.isDirectory()) return filesBelow(path);
  if (entry.isFile()) return [path];
  return [];
}

/** Every file below a directory. */
function filesBelow(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) =>
    childFile(entry, join(dir, entry.name)),
  );
}

function resolvePlaybook(input: string): string {
  if (input.startsWith("/")) return input;
  if (isFile(input)) {
    return join(resolve(dirname(input)), input.slice(input.lastIndexOf("/") + 1));
  }
  if (isFile(join(ANSIBLE_DIR, input))) return `${ANSIBLE_DIR}/${input}`;
  if (isFile(join(ANSIBLE_DIR, "playbooks", input))) return `${ANSIBLE_DIR}/playbooks/${input}`;
  ageDie(`no playbook at ${input}, ${ANSIBLE_DIR}/${input} or ${ANSIBLE_DIR}/playbooks/${input}`);
}

function warnVerboseArguments(playbookArgs: readonly string[]): void {
  for (const argument of playbookArgs) {
    if (
      argument === "-vvv" ||
      argument.startsWith("-vvvv") ||
      argument === "--diff" ||
      argument === "-D"
    ) {
      err(`warning: ${argument} can print decrypted values; do not use it with real secrets`);
    }
  }
}

async function decryptFile(identity: string, source: string, output: string): Promise<void> {
  const rc = await run(["age", "--decrypt", "--identity", identity, "--output", output, source]);
  if (rc !== 0) ageDie(`cannot decrypt ${source} with ${identity}`);
}

function copyInventoryGroupVars(work: string): void {
  mkdirSync(join(work, "inventory"), { recursive: true });
  cpSync(join(ANSIBLE_DIR, GROUP_VARS_DIR), join(work, GROUP_VARS_DIR), { recursive: true });
  // cp -R under umask 077 gives private copies; cpSync keeps the source modes, so they are narrowed here.
  for (const path of entriesBelow(join(work, GROUP_VARS_DIR))) {
    chmodSync(path, statSync(path).mode & PRIVATE_DIR_MODE);
  }
}

async function resolveInventory(
  choice: InventoryChoice,
  work: string,
  identity: string,
): Promise<string> {
  if (!choice.useAge) return choice.path;
  // Ansible loads group_vars from the directory next to the inventory file. The decrypted inventory lives in a
  // temporary directory, so its group_vars must travel with it; otherwise app_deploy_path, domain and the image
  // variables would disappear.
  copyInventoryGroupVars(work);
  const output = join(work, INVENTORY_HOSTS);
  await decryptFile(identity, choice.path, output);
  return output;
}

const [playbookArgument, ...args] = process.argv.slice(2);
setProgram(COMMAND);
enterCallerFolder(COMMAND, PLAYBOOK_OPTIONS);

const ANSIBLE_DIR = join(ROOT, "infrastructure/ansible");
const SECRETS = envOr("MEMOCARDS_SECRETS_AGE", join(ANSIBLE_DIR, "secrets.yml.age"));

if (playbookArgument === undefined) {
  out(USAGE);
  exit(2);
}
const PLAYBOOK = resolvePlaybook(playbookArgument);

ageRequireAge();
const identity = ageRequireIdentity();
if (!isReadable(SECRETS)) {
  ageDie(
    `no age-encrypted secrets at ${SECRETS}; create it with npm run ansible:secrets -- edit (see infrastructure/ansible/README.md)`,
  );
}
const inventoryChoice = chooseInventory(resolveInventoryPaths());
warnVerboseArguments(args);

const WORK = mkdtempSync(`${envOr("TMPDIR", "/tmp")}/memocards-ansible.`);
chmodSync(WORK, PRIVATE_DIR_MODE);
process.umask(PRIVATE_UMASK);
onCleanup(() => {
  // find WORK -type f -exec shred -u {} + 2>/dev/null; synchronous, because this also runs at exit.
  const files = commandExists("shred") ? filesBelow(WORK) : [];
  if (files.length > 0)
    spawnSync("shred", ["-u", ...files], { stdio: ["ignore", "ignore", "ignore"] });
  rmSync(WORK, { recursive: true, force: true });
});
setSignalExit(SIGNAL_EXIT_CODE);

await decryptFile(identity, SECRETS, join(WORK, "secrets.yml"));
const inventory = await resolveInventory(inventoryChoice, WORK, identity);

const { playbook } = await findAnsible("ansible-playbook");

process.env.ANSIBLE_CONFIG = join(ANSIBLE_DIR, "ansible.cfg");
exit(
  await run([...playbook, "-i", inventory, "-e", `@${WORK}/secrets.yml`, PLAYBOOK, ...args], {
    cwd: ANSIBLE_DIR,
  }),
);
