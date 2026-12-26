// What the check scripts that run Ansible plays against the fake docker (see fake-docker.ts) have in common: the play
// file with its safety gate, the environment of a play, the state of the fake, the health server and the run itself.
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";

import { err, exit, oneLine, runMerged, startHttpServer } from "./check.ts";
import { type Checks, createChecks } from "./expect.ts";

export const CALLS_LOG = "calls.log";
export const COMPOSE_FILES_LOG = "compose-files.log";

// Safety: the real docker must never be reached from a check, so every play starts with this task.
const GATE = `    - name: Gate, docker is the fake one
      ansible.builtin.command: docker --version
      register: gate
      changed_when: false
      failed_when: gate.stdout != "FAKE-DOCKER"
`;

/** Writes a play for localhost that first proves that docker is the fake one; tasks are YAML list items. */
export function writeFakePlay(file: string, name: string, tasks: string): void {
  writeFileSync(
    file,
    `---
- name: ${name} against a fake docker
  hosts: localhost
  connection: local
  gather_facts: false
  tasks:
${GATE}${tasks}`,
  );
}

/** ansible-playbook -e name=value for each entry. */
export function extraVars(values: Readonly<Record<string, string | number>>): string[] {
  return Object.entries(values).flatMap(([name, value]) => ["-e", `${name}=${String(value)}`]);
}

/** Removes the folders with their contents and makes them again. */
export function emptyFolders(...folders: string[]): void {
  for (const folder of folders) {
    rmSync(folder, { recursive: true, force: true });
    mkdirSync(folder, { recursive: true });
  }
}

/** Sets a file of the fake's state, see fake-docker.ts. */
export function setState(fakeDir: string, file: string, text: string): void {
  writeFileSync(join(fakeDir, file), text + "\n");
}
/** Sets the answers of docker inspect, for example seq.health.NAME: one word for each call. */
export function setAnswers(fakeDir: string, file: string, words: string): void {
  setState(fakeDir, file, words.replaceAll(" ", "\n"));
}

/** Serves files (path below the root to content) on the port until the script ends. */
export function serveFiles(
  work: string,
  port: number,
  files: Readonly<Record<string, string>>,
): void {
  const root = join(work, "www");
  for (const [path, content] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), content + "\n");
  }
  startHttpServer(port, root, join(work, "http.log"));
}

export interface FakePlays {
  readonly checks: Checks;
  /** Runs a command with the fake docker first on PATH; the checks then see its status and its output on one line. */
  readonly run: (command: string[]) => Promise<void>;
}

export function createFakePlays(work: string, fakeDir: string, cwd = work): FakePlays {
  const lastRun = join(work, "last-run.log");
  const checks = createChecks(fakeDir, lastRun);
  const env = { ...process.env, PATH: `${work}/bin:${String(process.env.PATH)}` };
  return {
    checks,
    run: async (command) => {
      const result = await runMerged(command, { cwd, env });
      writeFileSync(lastRun, result.out + "\n");
      checks.rc = result.rc;
      checks.output = oneLine(result.out);
    },
  };
}

export interface CopiedPlaysSetup {
  /** The calling script, used in messages. */
  script: string;
  playbook: string[];
  work: string;
  fakeDir: string;
  /** The folder of the Ansible copy, see copyAnsibleForCheck. */
  ans: string;
  deploy: string;
  port: number;
}

export interface CopiedPlays {
  readonly checks: Checks;
  /** Runs a playbook of the copy with the example secrets, the deploy folder, the port and one quick retry of a wait. */
  readonly play: (name: string, ...options: string[]) => Promise<void>;
}

const INVENTORY = ["-i", "../inventory/flow-hosts.ini"];
const NO_BECOME = extraVars({ ansible_become: "false" });

// The playbooks prune, start and remove containers, so a play with the same settings (become on, off by the extra
// variable, the same PATH) must reach the fake docker before any of them runs.
async function proveFakeDocker(setup: CopiedPlaysSetup, plays: FakePlays): Promise<void> {
  writeFileSync(
    join(setup.ans, "playbooks/gate.yml"),
    `---
- name: Gate
  hosts: vps
  become: true
  gather_facts: false
  tasks:
${GATE}`,
  );
  mkdirSync(setup.fakeDir, { recursive: true });
  await plays.run([...setup.playbook, ...INVENTORY, "gate.yml", ...NO_BECOME]);
  if (plays.checks.rc === 0) return;
  err(
    `${setup.script}: the gate failed, the fake docker is not the one that runs; nothing was run`,
  );
  err(plays.checks.output);
  exit(2);
}

/** Prepares the runs of the playbooks of a copied Ansible tree and proves first that they reach the fake docker. */
export async function createCopiedPlays(setup: CopiedPlaysSetup): Promise<CopiedPlays> {
  const plays = createFakePlays(setup.work, setup.fakeDir, join(setup.ans, "playbooks"));
  await proveFakeDocker(setup, plays);
  const values = extraVars({
    app_deploy_path: setup.deploy,
    app_port: setup.port,
    wait_retries: 1,
    wait_delay: 0,
  });
  const secrets = ["-e", `@${setup.ans}/secrets.yml`];
  return {
    checks: plays.checks,
    play: (name, ...options) =>
      plays.run([
        ...setup.playbook,
        ...INVENTORY,
        name,
        ...secrets,
        ...NO_BECOME,
        ...values,
        ...options,
      ]),
  };
}
