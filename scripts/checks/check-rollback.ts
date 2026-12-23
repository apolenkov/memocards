// Checks the rollback of deploy.yml: infrastructure/ansible/tasks/rollback.yml, which the rescue block imports.
//
// The rescue used to restore the old .env but not docker-compose.yml, waited for the health of the old container with a
// command that always failed, and printed "completed" after a first deploy that restored nothing. This script runs the
// real tasks file with ansible-core on localhost against a fake docker (see lib/fake-docker.ts) and a local HTTP
// server, with real backup files and a deploy directory in a temporary folder. It checks that both files are put back
// BEFORE docker compose starts the previous image by ID, that the summary says what really happened, and that no task
// fails before the summary is printed.
//
// ROLLBACK_TASKS=file runs another tasks file against the same cases, to see the checks fail on the old logic.
// Usage: npm run check:rollback
// Needs: ansible-core (found on PATH, or run through uvx or pipx) and python3 for the HTTP server. No docker, no host.
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";

import { findAnsible, setupFakeDocker } from "../lib/ansible.ts";
import {
  commandExists,
  envOr,
  err,
  exit,
  freePorts,
  lines,
  makeWork,
  oneLine,
  out,
  readOr,
  ROOT,
  runMerged,
  startHttpServer,
} from "../lib/check.ts";
import { createChecks } from "../lib/expect.ts";

const OLD_ENV = "OLD-ENV";
const OLD_COMPOSE = "OLD-COMPOSE";
const NEW_ENV = "NEW-ENV";
const NEW_COMPOSE = "NEW-COMPOSE";
const CALLS_LOG = "calls.log";
const COMPOSE_FILES_LOG = "compose-files.log";
const INSPECT_HEALTH = "inspect health";
const INSPECT_HEALTH_PREFIX = `${INSPECT_HEALTH} `;
const SUMMARY_ONLY_FAILS = "only the summary fails";
const SUMMARY_COMPLETED = "summary says completed";
const SUMMARY_FAILED = "summary says FAILED";
const SUMMARY_MANUAL = "summary asks for manual work";
const ROLLBACK_COMPLETED = "Deployment failed and rollback completed.";
const ROLLBACK_FAILED = "Deployment failed and rollback FAILED.";
const MANUAL_MESSAGE = "MANUAL INTERVENTION REQUIRED!";
const TASKS = envOr("ROLLBACK_TASKS", join(ROOT, "infrastructure/ansible/tasks/rollback.yml"));

if (!commandExists("python3")) {
  err("check-rollback: python3 is required");
  exit(2);
}
const { playbook } = await findAnsible("check-rollback");

const work = makeWork();
const fakeDir = setupFakeDocker(work);

// Two free ports: a local server answers 200 on one, nothing listens on the other.
const [portUp, portDown] = await freePorts(2);
if (portUp === undefined || portDown === undefined) {
  err("check-rollback: no free port");
  exit(2);
}
mkdirSync(join(work, "www/actuator"), { recursive: true });
writeFileSync(join(work, "www/actuator/health"), '{"status":"UP"}\n');
startHttpServer(portUp, join(work, "www"), join(work, "http.log"));

writeFileSync(
  join(work, "test.yml"),
  `---
- name: rollback.yml against a fake docker
  hosts: localhost
  connection: local
  gather_facts: false
  tasks:
    # Safety: the real docker must never be reached from here.
    - name: Gate, docker is the fake one
      ansible.builtin.command: docker --version
      register: gate
      changed_when: false
      failed_when: gate.stdout != "FAKE-DOCKER"

    # The failed deploy has run its waits before the rescue starts: the app container looked fine then. The rollback must
    # not read this old record as its own result.
    - name: Seed wait_results as the failed deploy left it
      ansible.builtin.set_fact:
        wait_results:
          memocards-app-prod: {state: healthy, ok: true}

    - name: The rollback under test
      ansible.builtin.import_tasks: ${TASKS}
`,
);

const PREV_ID = "sha256:1111111111111111111111111111111111111111111111111111111111111111";
const DEPLOY = join(work, "deploy");
const VARS = join(work, "vars.json");
const c = createChecks(fakeDir);

// A case: health (answers of docker inspect, spaces between), prev (id of the image that ran before, empty for a first
// deploy), envBak and compBak (the file was replaced and has a backup), up (a server answers 200 on the port), composeRc
// (exit code of docker compose).
interface Case {
  health: string;
  prev: string;
  envBak: boolean;
  compBak: boolean;
  up: boolean;
  composeRc: number;
}

function resetCaseDirectories(): void {
  for (const dir of [DEPLOY, join(work, "backup"), fakeDir]) {
    rmSync(dir, { recursive: true, force: true });
    mkdirSync(dir, { recursive: true });
  }
}

function writeCaseState(k: Case): void {
  writeFileSync(join(DEPLOY, ".env"), NEW_ENV + "\n");
  writeFileSync(join(DEPLOY, "docker-compose.yml"), NEW_COMPOSE + "\n");
  writeFileSync(join(work, "backup/env.bak"), OLD_ENV + "\n");
  writeFileSync(join(work, "backup/compose.bak"), OLD_COMPOSE + "\n");
  writeFileSync(
    join(fakeDir, "seq.health.memocards-app-prod"),
    k.health.replaceAll(" ", "\n") + "\n",
  );
  writeFileSync(join(fakeDir, "compose.rc"), `${String(k.composeRc)}\n`);
}

function backup(has: boolean, file: string): { backup_file?: string } {
  return has ? { backup_file: file } : {};
}

function writeCaseVars(k: Case): void {
  writeFileSync(
    VARS,
    JSON.stringify(
      {
        app_deploy_path: DEPLOY,
        app_port: String(k.up ? portUp : portDown),
        domain: "app.example.test",
        app_image_ref: "ghcr.io/apolenkov/memocards:0.5",
        env_file_result: backup(k.envBak, join(work, "backup/env.bak")),
        compose_file_result: backup(k.compBak, join(work, "backup/compose.bak")),
        current_image_id: { stdout: k.prev },
        current_image_backup: { stdout: k.prev === "" ? "" : "ghcr.io/apolenkov/memocards:0.4" },
      },
      null,
      2,
    ) + "\n",
  );
}

function rollbackArguments(): string[] {
  return [
    ...playbook,
    "test.yml",
    "-e",
    `@${VARS}`,
    "-e",
    "wait_retries=2",
    "-e",
    "wait_delay=0",
    "-e",
    "rollback_http_retries=1",
    "-e",
    "rollback_http_delay=0",
  ];
}

async function runCase(k: Case): Promise<void> {
  resetCaseDirectories();
  writeCaseState(k);
  writeCaseVars(k);
  const result = await runMerged(rollbackArguments(), {
    cwd: work,
    env: { ...process.env, PATH: `${work}/bin:${String(process.env.PATH)}` },
  });
  c.output = oneLine(result.out);
}

const occurrences = (text: string, part: string): number => text.split(part).length - 1;
// The summary is the only failure: no task fails before it, so the summary is printed.
function onlySummaryFails(name: string): void {
  const n = occurrences(c.output, "fatal: [localhost]");
  const s = occurrences(c.output, "Deployment failed and rollback");
  c.check(
    n === 1 && s >= 1,
    name,
    `${name} (${String(n)} failed task(s), summary printed ${String(s)} time(s))`,
  );
}
/** The number of the first line of calls.log that starts with the text, or "" (grep -n ... | head -1 | cut -d: -f1). */
function firstLine(start: string): string {
  const index = lines(readOr(join(fakeDir, CALLS_LOG))).findIndex((line) => line.startsWith(start));
  return index < 0 ? "" : String(index + 1);
}

const base: Case = {
  health: "healthy",
  prev: PREV_ID,
  envBak: true,
  compBak: true,
  up: false,
  composeRc: 0,
};

out("--- case 1: the previous image is healthy again, both files had backups");
await runCase({ ...base, health: "starting healthy" });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text(SUMMARY_COMPLETED, ROLLBACK_COMPLETED);
c.text(
  "summary says that compose started the previous image",
  "Docker Compose: started the previous image",
);
c.text(
  "summary names the restored image",
  `Restored image: ghcr.io/apolenkov/memocards:0.4 (${PREV_ID})`,
);
c.log("compose starts the previous image by ID", `compose APP_IMAGE=${PREV_ID}`, CALLS_LOG);
c.log(".env is the old one when compose starts", OLD_ENV, COMPOSE_FILES_LOG);
c.log("docker-compose.yml is the old one when compose starts", OLD_COMPOSE, COMPOSE_FILES_LOG);
c.noLog("no new file is read by compose", "NEW-", COMPOSE_FILES_LOG);
c.file(".env stays restored", join(DEPLOY, ".env"), OLD_ENV);
c.file("docker-compose.yml stays restored", join(DEPLOY, "docker-compose.yml"), OLD_COMPOSE);
const firstCompose = firstLine("compose ");
const firstInspect = firstLine(INSPECT_HEALTH_PREFIX);
const healthName = "the health is asked after compose started the old image";
c.check(
  firstCompose !== "" && firstInspect !== "" && Number(firstCompose) < Number(firstInspect),
  healthName,
  `${healthName} (compose line ${firstCompose || "none"}, inspect line ${firstInspect || "none"})`,
);

out("--- case 2: no file changed, so there are no backups");
await runCase({ ...base, envBak: false, compBak: false });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text(SUMMARY_COMPLETED, ROLLBACK_COMPLETED);
c.log("files are left as they were: .env", NEW_ENV, COMPOSE_FILES_LOG);
c.log("files are left as they were: docker-compose.yml", NEW_COMPOSE, COMPOSE_FILES_LOG);

out("--- case 3: the old container stays unhealthy and nothing answers on HTTP");
await runCase({ ...base, health: "unhealthy" });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text(SUMMARY_FAILED, ROLLBACK_FAILED);
c.text("summary shows the real docker health", "Docker Health: unhealthy");
c.text(SUMMARY_MANUAL, MANUAL_MESSAGE);
c.noText("summary does not name a restored image", "Restored image");

out("--- case 4: first deploy, no image ran before, and something answers 200 on the port");
await runCase({ ...base, prev: "", up: true });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text("summary says not attempted", "was NOT ATTEMPTED");
c.noText("summary does not say completed", "rollback completed");
c.noLog("compose is not started", "compose ", CALLS_LOG);
c.noLog("the health of a container is not asked", INSPECT_HEALTH, CALLS_LOG);
c.text(SUMMARY_MANUAL, MANUAL_MESSAGE);

out("--- case 5: docker cannot tell the health, but HTTP answers 200");
await runCase({ ...base, health: "ERROR", up: true });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text(SUMMARY_COMPLETED, ROLLBACK_COMPLETED);

out("--- case 6: docker compose fails during the rollback");
await runCase({ ...base, health: "unhealthy", composeRc: 1 });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text(SUMMARY_FAILED, ROLLBACK_FAILED);

// The container of the failed deploy can be up and healthy when docker compose fails. Its health says nothing about the
// rollback: the summary must not call the rollback completed or name a restored image.
out(
  "--- case 7: docker compose fails during the rollback, the container is healthy and HTTP answers 200",
);
await runCase({ ...base, up: true, composeRc: 1 });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text(SUMMARY_FAILED, ROLLBACK_FAILED);
c.text("summary shows the exit code of compose", "Docker Compose: failed, exit code 1");
c.text(SUMMARY_MANUAL, MANUAL_MESSAGE);
c.noText("summary does not name a restored image", "Restored image");
c.noText("summary does not say completed", "rollback completed");
c.noLog(
  "the health of the container is not asked after a failed compose",
  INSPECT_HEALTH,
  CALLS_LOG,
);

out(
  "--- case 8: docker compose fails during the rollback, docker cannot tell the health, HTTP answers 200",
);
await runCase({ ...base, health: "ERROR", up: true, composeRc: 1 });
onlySummaryFails(SUMMARY_ONLY_FAILS);
c.text(SUMMARY_FAILED, ROLLBACK_FAILED);

c.finish("check-rollback");
