// Shared readiness gate for make start and the local demo. No probe may outlive the deadline.
import { spawnSync } from "node:child_process";

import { err, exit, nonEmptyOr, sleep } from "./lib/check.ts";

const DEADLINE_MS = 90_000;
// A loaded Docker daemon can take several seconds to answer; the limit only frees the loop from a hung call.
const PROBE_MS = 10_000;
const RETRY_MS = 1_000;

const [program, ...compose] = process.argv.slice(2);
if (!program) {
  err("Usage: node scripts/wait-postgres.ts docker compose [options]");
  exit(1);
}
const user = nonEmptyOr(process.env.DB_USER, "memocards_user");
const database = nonEmptyOr(process.env.DB_NAME, "memocards");
const deadline = performance.now() + DEADLINE_MS;
const remaining = (): number => Math.max(0, Math.ceil(deadline - performance.now()));

function docker(args: string[]): ReturnType<typeof spawnSync> {
  return spawnSync(program ?? "", [...compose, ...args], {
    encoding: "utf8",
    timeout: Math.max(1, Math.min(PROBE_MS, remaining())),
    killSignal: "SIGKILL",
  });
}

function ready(): boolean {
  return docker(["exec", "-T", "postgres", "pg_isready", "-U", user, "-d", database]).status === 0;
}

// Only a listing that succeeded proves a stop: a timeout or an error of ps says nothing about the container.
function stopped(): boolean {
  const result = docker(["ps", "--status", "running", "--services", "postgres"]);
  return result.status === 0 && String(result.stdout).trim() !== "postgres";
}

while (remaining() > 0) {
  if (ready()) exit(0);
  if (remaining() === 0) break;
  const containerStopped = stopped();
  if (remaining() > 0 && containerStopped) {
    err("PostgreSQL container is not running. Check docker compose ps and logs for postgres.");
    exit(1);
  }
  await sleep(Math.min(RETRY_MS, remaining()));
}

err(
  "PostgreSQL did not become ready within 90 seconds. Check docker compose ps and logs for postgres.",
);
exit(1);
