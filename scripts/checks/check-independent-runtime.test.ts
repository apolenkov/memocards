// Regression checks for the local demo and deployment operations. Only fake Docker is used.
import assert from "node:assert/strict";
import { copyFileSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT, runMerged } from "../lib/check.ts";

const EXECUTABLE = 0o755;
const BACKUP_TEMPLATE = "infrastructure/ansible/roles/backup/templates/backup-db.sh.j2";
const PRUNE_FILES = [
  "infrastructure/ansible/playbooks/deploy.yml",
  "infrastructure/ansible/playbooks/setup.yml",
  "infrastructure/ansible/roles/monitoring/tasks/main.yml",
];

const HOST_DOCKER = `#!/bin/sh
case "$1" in
  ps) echo memocards-postgres-prod ;;
  exec) printf 'PGDMP' ;;
  *) exit 64 ;;
esac
`;

function source(path: string): string {
  return readFileSync(join(ROOT, path), "utf8");
}

function backupWork(): string {
  const work = makeWork();
  for (const folder of ["daily", "logs"]) mkdirSync(join(work, folder));
  const script = source(BACKUP_TEMPLATE)
    .replaceAll("{{ backup_path }}", work)
    .replaceAll("{{ db_name }}", "memocards")
    .replaceAll("{{ db_user }}", "memocards_user");
  writeFileSync(join(work, "backup-db.sh"), script, { mode: EXECUTABLE });
  writeFileSync(join(work, "docker"), HOST_DOCKER, { mode: EXECUTABLE });
  return work;
}

function backup(work: string, status: number): Promise<{ rc: number; out: string }> {
  writeFileSync(join(work, "verify-backup.sh"), `#!/bin/sh\nexit ${String(status)}\n`, {
    mode: EXECUTABLE,
  });
  return runMerged(["bash", join(work, "backup-db.sh")], {
    cwd: work,
    env: { ...process.env, PATH: `${work}:${String(process.env.PATH)}` },
  });
}

await test("a failed backup verification returns failure but preserves the dump", async () => {
  const work = backupWork();
  const result = await backup(work, 1);
  assert.equal(result.rc, 1, result.out);
  assert.match(result.out, /Backup verification failed/);
  assert.equal(readdirSync(join(work, "daily")).length, 1);
});

await test("a verified backup still returns success", async () => {
  const work = backupWork();
  const result = await backup(work, 0);
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /Backup verification passed/);
  assert.equal(readdirSync(join(work, "daily")).length, 1);
});

await test("both local launch paths use the shared bounded database readiness check", () => {
  assert.match(source("Makefile"), /node scripts\/wait-postgres\.ts/);
  assert.match(source("scripts/demo.ts"), /scripts\/wait-postgres\.ts/);
  const wait = source("scripts/wait-postgres.ts");
  assert.match(wait, /90_000/u);
});

await test("the local Java demo and development server bind only to loopback", () => {
  assert.match(source("scripts/demo.ts"), /--server\.address=127\.0\.0\.1/u);
  assert.match(source("Makefile"), /--server\.address=127\.0\.0\.1/u);
  assert.match(
    source("src/main/resources/application.yml"),
    /address: \$\{SERVER_ADDRESS:127\.0\.0\.1\}/u,
  );
  const compose = source("docker-compose.dev.yml");
  assert.match(compose, /127\.0\.0\.1:8080:8080/u);
  assert.match(compose, /SERVER_ADDRESS: 0\.0\.0\.0/u);
});

const FAKE_PRUNE = `#!/bin/sh
[ "$1" = container ] && [ "$2" = prune ] && [ "$3" = -f ] || exit 64
if [ "$*" = 'container prune -f --filter label=com.docker.compose.project=memocards-prod' ]; then
  rm own-container
else
  rm own-container foreign-container
fi
`;

function pruneCommand(path: string): string {
  const found = /^\s*cmd: docker container prune .+$/mu.exec(source(path));
  assert.ok(found);
  return found[0].trim().slice("cmd: ".length);
}

for (const path of PRUNE_FILES) {
  await test(`container cleanup preserves a foreign stopped container in ${path}`, async () => {
    const work = makeWork();
    writeFileSync(join(work, "docker"), FAKE_PRUNE, { mode: EXECUTABLE });
    for (const name of ["own-container", "foreign-container"]) writeFileSync(join(work, name), "");
    const result = await runMerged(pruneCommand(path).split(" "), {
      cwd: work,
      env: { ...process.env, PATH: `${work}:${String(process.env.PATH)}` },
    });
    assert.equal(result.rc, 0, result.out);
    assert.deepEqual(readdirSync(work).toSorted(), ["docker", "foreign-container"]);
  });
}

const READINESS_DOCKER = `#!/bin/sh
case "$*" in
  *"pg_isready"*) exit "\${FAKE_READY:-1}" ;;
  *"ps --status running --services postgres"*) printf '%s' "\${FAKE_RUNNING:-}" ;;
  *"up -d postgres"*|*"ps -q postgres"|info) exit 0 ;;
  *) exit 64 ;;
esac
`;

function readinessWork(): string {
  const work = makeWork();
  writeFileSync(join(work, "docker"), READINESS_DOCKER, { mode: EXECUTABLE });
  mkdirSync(join(work, "scripts", "lib"), { recursive: true });
  for (const path of ["Makefile", "scripts/wait-postgres.ts", "scripts/lib/check.ts"]) {
    copyFileSync(join(ROOT, path), join(work, path));
  }
  writeFileSync(
    join(work, "clock.mjs"),
    "let now = 0; Object.defineProperty(performance, 'now', { value: () => (now += 10000) });",
  );
  return work;
}

function readiness(work: string, env: NodeJS.ProcessEnv): Promise<{ rc: number; out: string }> {
  return runMerged(["make", "start"], {
    cwd: work,
    env: { ...process.env, PATH: `${work}:${String(process.env.PATH)}`, ...env },
  });
}

await test("make start stops when the database container has stopped", async () => {
  const result = await readiness(readinessWork(), {});
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /PostgreSQL container is not running/);
  assert.doesNotMatch(result.out, /PostgreSQL is ready/);
});

await test("make start stops at the readiness deadline even when the container is running", async () => {
  const work = readinessWork();
  const result = await readiness(work, {
    FAKE_RUNNING: "postgres",
    NODE_OPTIONS: `--import=${join(work, "clock.mjs")}`,
  });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /did not become ready within 90 seconds/);
});

await test("make start still succeeds when the database answers", async () => {
  const result = await readiness(readinessWork(), { FAKE_READY: "0" });
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /PostgreSQL is ready/);
});

function demoWork(): string {
  const work = readinessWork();
  mkdirSync(join(work, "bin"));
  for (const path of [
    "package.json",
    ".env.example",
    "scripts/demo.ts",
    "scripts/lib/demo-health.ts",
  ]) {
    copyFileSync(join(ROOT, path), join(work, path));
  }
  writeFileSync(join(work, "bin", "java"), `#!/bin/sh\necho 'openjdk version "21"'\n`, {
    mode: EXECUTABLE,
  });
  for (const command of ["lsof", "curl"]) {
    writeFileSync(join(work, command), "#!/bin/sh\nexit 1\n", { mode: EXECUTABLE });
  }
  return work;
}

await test("make demo refuses to build the app when its database container stops", async () => {
  const work = demoWork();
  const result = await runMerged(["make", "demo"], {
    cwd: work,
    env: { ...process.env, JAVA_HOME: work, PATH: `${work}:${String(process.env.PATH)}` },
  });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /PostgreSQL container is not running/);
  assert.doesNotMatch(result.out, /Building application jar/);
});
