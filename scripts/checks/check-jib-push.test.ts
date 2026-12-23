// Regression test: the jib-push check must isolate its temporary repository from the caller Git environment.
import assert from "node:assert/strict";
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { capture, makeWork, ROOT, run, runMerged } from "../lib/check.ts";

async function gitIn(probe: string, env: NodeJS.ProcessEnv, ...args: string[]): Promise<void> {
  const rc = await run(["git", ...args], { cwd: probe, env });
  assert.equal(rc, 0, `git ${args.join(" ")} failed`);
}

async function createProbeRepository(probe: string, cleanEnv: NodeJS.ProcessEnv): Promise<string> {
  await gitIn(probe, cleanEnv, "init", "-q", "--template=");
  await gitIn(probe, cleanEnv, "config", "user.name", "check");
  await gitIn(probe, cleanEnv, "config", "user.email", "check@example.com");
  await gitIn(probe, cleanEnv, "config", "commit.gpgsign", "false");
  writeFileSync(join(probe, "tracked"), "committed\n");
  await gitIn(probe, cleanEnv, "add", "tracked");
  await gitIn(probe, cleanEnv, "commit", "-qm", "init");
  const head = await capture(["git", "rev-parse", "HEAD"], { cwd: probe, env: cleanEnv });
  assert.equal(head.rc, 0, head.stdout);
  return head.stdout;
}

async function verifyIsolation(
  probe: string,
  cleanEnv: NodeJS.ProcessEnv,
  head: string,
): Promise<void> {
  const localEnv = {
    ...cleanEnv,
    GIT_DIR: join(probe, ".git"),
    GIT_WORK_TREE: probe,
    GIT_INDEX_FILE: join(probe, ".git/index"),
  };
  const result = await runMerged(
    [process.execPath, join(ROOT, "scripts/checks/check-jib-push.ts")],
    {
      cwd: ROOT,
      env: localEnv,
    },
  );
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /check-jib-push: all checks passed/);
  const after = await capture(["git", "rev-parse", "HEAD"], { cwd: probe, env: cleanEnv });
  assert.equal(after.rc, 0, after.stdout);
  assert.equal(after.stdout, head);
  const status = await capture(["git", "status", "--porcelain"], { cwd: probe, env: cleanEnv });
  assert.equal(status.rc, 0, status.stdout);
  assert.equal(status.stdout, "");
}

await test("check-jib-push works with local Git environment variables set", async () => {
  const cleanEnv = Object.fromEntries(
    Object.entries(process.env).filter(([name]) => !name.startsWith("GIT_")),
  );
  const probe = makeWork();
  const head = await createProbeRepository(probe, cleanEnv);
  await verifyIsolation(probe, cleanEnv, head);
});
