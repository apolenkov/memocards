// Regression checks for the local demo and database readiness. Only fake Docker is used.
import assert from "node:assert/strict";
import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT, runMerged, source } from "../lib/check.ts";

const EXECUTABLE = 0o755;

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

const READINESS_DOCKER = `#!/bin/sh
printf '%s\\n' "$*" >> docker-calls
case "$*" in
  *"pg_isready"*|*"ps --status running"*) sleep "\${FAKE_DELAY:-0}" ;;
esac
case "$*" in
  *"pg_isready"*) exit "\${FAKE_READY:-1}" ;;
  *"ps --status running --services postgres"*)
    printf '%s' "\${FAKE_RUNNING:-}"
    exit "\${FAKE_PS_STATUS:-0}" ;;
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

async function assertReadinessDeadline(env: NodeJS.ProcessEnv): Promise<void> {
  const work = readinessWork();
  const result = await readiness(work, {
    ...env,
    NODE_OPTIONS: `--import=${join(work, "clock.mjs")}`,
  });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /did not become ready within 90 seconds/);
}

await test("make start stops at the readiness deadline even when the container is running", async () => {
  await assertReadinessDeadline({ FAKE_RUNNING: "postgres" });
});

await test("make start still succeeds when the database answers", async () => {
  const result = await readiness(readinessWork(), { FAKE_READY: "0" });
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /PostgreSQL is ready/);
});

await test("make start waits for docker that needs seconds to answer", async () => {
  const result = await readiness(readinessWork(), { FAKE_READY: "0", FAKE_DELAY: "4" });
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /PostgreSQL is ready/);
});

await test("make start does not take a failed container listing for a stopped container", async () => {
  await assertReadinessDeadline({ FAKE_PS_STATUS: "1" });
});

await test("make start reports the deadline when listing finishes at the deadline", async () => {
  const work = readinessWork();
  writeFileSync(
    join(work, "clock.mjs"),
    "let now = 0; Object.defineProperty(performance, 'now', { value: () => (now += 20000) });",
  );
  const result = await readiness(work, { NODE_OPTIONS: `--import=${join(work, "clock.mjs")}` });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /did not become ready within 90 seconds/);
  assert.doesNotMatch(result.out, /PostgreSQL container is not running/);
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

async function busyDemoPort(port: string, override: string): Promise<void> {
  const work = demoWork();
  const localEnv = "SERVER_PORT=8080\n";
  writeFileSync(join(work, ".env"), localEnv);
  writeFileSync(
    join(work, "lsof"),
    `#!/bin/sh\ncase "$*" in *"-iTCP:${port} "*) exit 0 ;; *) exit 1 ;; esac\n`,
    { mode: EXECUTABLE },
  );
  const result = await runMerged(["make", "demo"], {
    cwd: work,
    env: {
      ...process.env,
      JAVA_HOME: work,
      PATH: `${work}:${String(process.env.PATH)}`,
      SERVER_PORT: override,
    },
  });
  assert.notEqual(result.rc, 0);
  assert.ok(result.out.includes(`Port ${port} is busy`), result.out);
  assert.doesNotMatch(result.out, /Starting PostgreSQL|Building application jar/u);
  assert.equal(readFileSync(join(work, "docker-calls"), "utf8"), "info\n");
  assert.equal(readFileSync(join(work, ".env"), "utf8"), localEnv);
}

await test("make demo stops before touching PostgreSQL when its app port is occupied", async () => {
  await busyDemoPort("8080", "");
});

await test("make demo checks the explicit port override rather than the .env port", async () => {
  await busyDemoPort("8081", "8081");
});
