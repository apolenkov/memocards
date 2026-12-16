// Runs any Ansible playbook with the age-encrypted production secrets and inventory; see USAGE below.
// scripts/ansible-playbook.sh runs this file with the path it was invoked by first, then its own arguments.
//
// The decrypted files live in a private temporary directory (mode 0700, files 0600 under umask 077) that is shredded,
// when shred exists, and removed on exit and on HUP, INT or TERM. On a signal the script waits until the running command
// has ended and exits with 130. Nothing here prints a secret.
import { spawnSync } from "node:child_process";
import { chmodSync, cpSync, mkdirSync, mkdtempSync, readdirSync, rmSync, statSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import {
  commandExists,
  err,
  exit,
  isFile,
  isReadable,
  onCleanup,
  outRaw,
  ROOT,
  run,
  setSignalExit,
} from "./lib-check.ts";
import { ageDie, ageRequireAge, ageRequireIdentity, setProgram } from "./lib-age.ts";
import { findAnsible } from "./lib-ansible.ts";

const USAGE = `Runs any Ansible playbook with the age-encrypted production secrets and inventory.

Usage:
  scripts/ansible-playbook.sh PLAYBOOK [ansible-playbook arguments...]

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

const [invoked = "ansible-playbook.sh", ...args] = process.argv.slice(2);
setProgram(invoked);

const ANSIBLE_DIR = join(ROOT, "infrastructure/ansible");
const SECRETS = process.env.MEMOCARDS_SECRETS_AGE || join(ANSIBLE_DIR, "secrets.yml.age");
let INVENTORY_AGE: string;
let INVENTORY_PLAIN: string;
if (process.env.MEMOCARDS_INVENTORY_AGE) {
  INVENTORY_AGE = process.env.MEMOCARDS_INVENTORY_AGE;
  INVENTORY_PLAIN = "";
} else if (process.env.MEMOCARDS_INVENTORY) {
  INVENTORY_AGE = "";
  INVENTORY_PLAIN = process.env.MEMOCARDS_INVENTORY;
} else {
  INVENTORY_AGE = join(ANSIBLE_DIR, "inventory/hosts.yml.age");
  INVENTORY_PLAIN = join(ANSIBLE_DIR, "inventory/hosts.yml");
}

if (args.length < 1) {
  outRaw(USAGE);
  exit(2);
}
let PLAYBOOK = args.shift() as string;

if (!PLAYBOOK.startsWith("/")) {
  if (isFile(PLAYBOOK)) {
    PLAYBOOK = join(resolve(dirname(PLAYBOOK)), PLAYBOOK.slice(PLAYBOOK.lastIndexOf("/") + 1));
  } else if (isFile(join(ANSIBLE_DIR, PLAYBOOK))) {
    PLAYBOOK = `${ANSIBLE_DIR}/${PLAYBOOK}`;
  } else if (isFile(join(ANSIBLE_DIR, "playbooks", PLAYBOOK))) {
    PLAYBOOK = `${ANSIBLE_DIR}/playbooks/${PLAYBOOK}`;
  } else {
    ageDie(
      `no playbook at ${PLAYBOOK}, ${ANSIBLE_DIR}/${PLAYBOOK} or ${ANSIBLE_DIR}/playbooks/${PLAYBOOK}`,
    );
  }
}

ageRequireAge();
const identity = ageRequireIdentity();
if (!isReadable(SECRETS)) {
  ageDie(
    `no age-encrypted secrets at ${SECRETS}; create it with scripts/ansible-secrets.sh edit (see infrastructure/ansible/README.md)`,
  );
}

let inventory = "";
let inventoryTemp = "";
if (isReadable(INVENTORY_AGE)) {
  inventoryTemp = "age";
} else if (isReadable(INVENTORY_PLAIN)) {
  inventory = INVENTORY_PLAIN;
} else {
  ageDie(
    `no inventory at ${INVENTORY_AGE || "<unset>"} or ${INVENTORY_PLAIN || "<unset>"}; create the age inventory from inventory/hosts.yml.example`,
  );
}

for (const argument of args) {
  if (
    argument === "-vvv" ||
    argument.startsWith("-vvvv") ||
    argument === "--diff" ||
    argument === "-D"
  ) {
    err(`warning: ${argument} can print decrypted values; do not use it with real secrets`);
  }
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

/** Every file below a directory. */
function filesBelow(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name);
    return entry.isDirectory() ? filesBelow(path) : entry.isFile() ? [path] : [];
  });
}

const WORK = mkdtempSync(`${process.env.TMPDIR || "/tmp"}/memocards-ansible.`);
chmodSync(WORK, 0o700);
process.umask(0o077);
onCleanup(() => {
  // find WORK -type f -exec shred -u {} + 2>/dev/null; synchronous, because this also runs at exit.
  const files = commandExists("shred") ? filesBelow(WORK) : [];
  if (files.length > 0)
    spawnSync("shred", ["-u", ...files], { stdio: ["ignore", "ignore", "ignore"] });
  rmSync(WORK, { recursive: true, force: true });
});
setSignalExit(130);

if (
  (await run([
    "age",
    "--decrypt",
    "--identity",
    identity,
    "--output",
    join(WORK, "secrets.yml"),
    SECRETS,
  ])) !== 0
) {
  ageDie(`cannot decrypt ${SECRETS} with ${identity}`);
}

if (inventoryTemp === "age") {
  // Ansible loads group_vars from the directory next to the inventory file. The decrypted inventory lives in a
  // temporary directory, so its group_vars must travel with it; otherwise app_deploy_path, domain and the image
  // variables would disappear.
  mkdirSync(join(WORK, "inventory"), { recursive: true });
  cpSync(join(ANSIBLE_DIR, "inventory/group_vars"), join(WORK, "inventory/group_vars"), {
    recursive: true,
  });
  // cp -R under umask 077 gives private copies; cpSync keeps the source modes, so they are narrowed here.
  for (const path of entriesBelow(join(WORK, "inventory/group_vars")))
    chmodSync(path, statSync(path).mode & 0o700);
  if (
    (await run([
      "age",
      "--decrypt",
      "--identity",
      identity,
      "--output",
      join(WORK, "inventory/hosts.yml"),
      INVENTORY_AGE,
    ])) !== 0
  ) {
    ageDie(`cannot decrypt ${INVENTORY_AGE} with ${identity}`);
  }
  inventory = join(WORK, "inventory/hosts.yml");
}

const { playbook } = await findAnsible("ansible-playbook");

process.env.ANSIBLE_CONFIG = join(ANSIBLE_DIR, "ansible.cfg");
exit(
  await run([...playbook, "-i", inventory, "-e", `@${WORK}/secrets.yml`, PLAYBOOK, ...args], {
    cwd: ANSIBLE_DIR,
  }),
);
