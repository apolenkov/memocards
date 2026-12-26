// Finds the commands that run ansible-core and ansible-playbook: from PATH, else uvx, else pipx.
//
// ANSIBLE_CORE_SPEC (for example "ansible-core==2.16.*") runs a chosen version through uvx or pipx even when ansible is
// on PATH. The default is ansible-core>=2.15, the floor of infrastructure/ansible/requirements.txt. With uvx, UV_PYTHON
// picks the interpreter, for a version that does not run on the newest Python.
import { copyFileSync, cpSync, mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

import { capture, commandExists, err, exit, out, ROOT } from "./check.ts";
import { makeFakeDocker } from "./make-fake-docker.ts";

const ANSIBLE_PLAYBOOK = "ansible-playbook";

export interface Ansible {
  ansible: string[];
  playbook: string[];
}

export interface AnsibleEnvironment {
  fakeDir?: string;
  retry?: boolean;
  config?: boolean;
  extraEnv?: Readonly<Record<string, string>>;
}

/** Sets the Ansible environment of a check script and, when requested, writes its temporary ansible.cfg. */
export function setupAnsible(work: string, setup: AnsibleEnvironment = {}): void {
  const values: Record<string, string> = {
    ANSIBLE_HOME: join(work, ".ansible"),
    ANSIBLE_NOCOLOR: "1",
    ANSIBLE_LOCALHOST_WARNING: "False",
    ANSIBLE_INVENTORY_UNPARSED_WARNING: "False",
    ...(setup.extraEnv ?? {}),
  };
  if (setup.fakeDir !== undefined) values.FAKE_DIR = setup.fakeDir;
  if (setup.retry) values.ANSIBLE_RETRY_FILES_ENABLED = "False";
  if (setup.config) values.ANSIBLE_CONFIG = join(work, "ansible.cfg");
  Object.assign(process.env, values);
  if (setup.config) writeFileSync(join(work, "ansible.cfg"), "[defaults]\n");
}

/** Writes the fake docker tools and configures Ansible for a temporary check folder; returns the fake state folder. */
export function setupFakeDocker(
  work: string,
  extraEnv: Readonly<Record<string, string>> = {},
): string {
  makeFakeDocker(work);
  const fakeDir = join(work, "state");
  setupAnsible(work, { fakeDir, retry: true, config: true, extraEnv });
  return fakeDir;
}

export interface AnsibleCopy {
  repo: string;
  ans: string;
  source: string;
}

/** Copies the Ansible tree and a local inventory for a check script working in a temporary folder. */
export function copyAnsibleForCheck(work: string): AnsibleCopy {
  const repo = join(work, "repo");
  const ans = join(repo, "infrastructure/ansible");
  const source = join(ROOT, "infrastructure/ansible");
  mkdirSync(join(ans, "roles"), { recursive: true });
  for (const dir of ["playbooks", "tasks", "inventory"]) {
    cpSync(join(source, dir), join(ans, dir), { recursive: true });
  }
  copyFileSync(join(source, "secrets.yml.example"), join(ans, "secrets.yml"));
  writeFileSync(
    join(ans, "inventory/flow-hosts.ini"),
    "[vps]\nlocalhost ansible_connection=local ansible_python_interpreter=auto_silent\n",
  );
  return { repo, ans, source };
}

interface ModuleCall {
  module: string;
  argument: string;
  vars: readonly string[];
}
/** ansible localhost -m MODULE -a ARGUMENTS with extra variables: @file, JSON or name=value, the last one wins. */
export function localModule(ansible: string[], call: ModuleCall): string[] {
  const values = [...call.vars, "ansible_python_interpreter=auto_silent"].flatMap((v) => ["-e", v]);
  return [
    ...ansible,
    ...["localhost", "-i", "localhost,", "-c", "local"],
    ...["-m", `ansible.builtin.${call.module}`, "-a", call.argument],
    ...values,
  ];
}

function findAnsibleCommands(spec: string, chosen: string, name: string): Ansible {
  if (chosen === "" && commandExists("ansible")) {
    return { ansible: ["ansible"], playbook: [ANSIBLE_PLAYBOOK] };
  }
  if (commandExists("uvx")) {
    return {
      ansible: ["uvx", "--from", spec, "ansible"],
      playbook: ["uvx", "--from", spec, ANSIBLE_PLAYBOOK],
    };
  }
  if (commandExists("pipx")) {
    return {
      ansible: ["pipx", "run", "--spec", spec, "ansible"],
      playbook: ["pipx", "run", "--spec", spec, ANSIBLE_PLAYBOOK],
    };
  }
  err(`${name}: ansible, uvx or pipx is required`);
  exit(2);
}

/** Picks the commands and prints them with the version; name is the calling script, used in messages. */
export async function findAnsible(name: string): Promise<Ansible> {
  const chosen = process.env.ANSIBLE_CORE_SPEC ?? "";
  const spec = chosen || "ansible-core>=2.15";
  const found = findAnsibleCommands(spec, chosen, name);
  const version = (
    await capture([...found.ansible, "--version"], { stderr: "ignore" })
  ).stdout.split("\n")[0];
  const versionLabel = version === undefined || version === "" ? "version unknown" : version;
  out(`${name}: ansible command: ${found.ansible.join(" ")} (${versionLabel})`);
  return found;
}
