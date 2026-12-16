// Checks that make jib-push publishes only from a working tree without changes to tracked files.
//
// The image version comes from git describe --dirty. A tracked file changed before the publish, for example by an
// earlier build, would tag the image "<version>-dirty", and a deploy by the version tag would not find it.
// The Makefile is copied into a temporary repository and Gradle is replaced by a stub, so nothing is built or pushed.
//
// Usage: scripts/check-jib-push.sh
// Needs: git and make.
import { chmodSync, copyFileSync, existsSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { capture, err, exit, makeWork, out, ROOT, run, runToFile } from "./lib-check.ts";

type Outcome = "publishes" | "refuses";

const work = makeWork();
const tracked = join(work, "tracked");
const calls = join(work, "gradle-calls");

// A caller that exports local Git variables must not direct the fixture commits to its own repository.
const localVariables = await capture(["git", "rev-parse", "--local-env-vars"]);
if (localVariables.rc !== 0) exit(localVariables.rc);
const localNames = new Set(localVariables.stdout.split("\n").filter((name) => name !== ""));
const gitEnv = Object.fromEntries(
  Object.entries(process.env).filter(([name]) => !localNames.has(name)),
);

/** git -C WORK ARGS; a failing git ends the script with its status, as set -e does. */
async function git(...args: string[]): Promise<void> {
  const rc = await run(["git", "-C", work, ...args], { env: gitEnv });
  if (rc !== 0) exit(rc);
}

copyFileSync(join(ROOT, "Makefile"), join(work, "Makefile"));
writeFileSync(join(work, "gradle-stub"), '#!/bin/sh\necho "$@" >>gradle-calls\n');
chmodSync(join(work, "gradle-stub"), 0o755);
writeFileSync(tracked, "committed\n");
await git("init", "-q", "--template=");
await git("add", "Makefile", "gradle-stub", "tracked");
await git(
  "-c",
  "user.name=check",
  "-c",
  "user.email=check@example.com",
  "-c",
  "commit.gpgsign=false",
  "commit",
  "-qm",
  "init",
);

let failures = 0;
async function check(name: string, expected: Outcome): Promise<void> {
  rmSync(calls, { force: true });
  const rc = await runToFile(
    ["make", "-C", work, "jib-push", "GRADLE=./gradle-stub"],
    join(work, "make.log"),
    { env: gitEnv },
  );
  const actual: Outcome = existsSync(calls) ? "publishes" : "refuses";
  const passed = actual === expected && (expected === "publishes" ? rc === 0 : rc !== 0);
  if (passed) {
    out(`ok    ${name.padEnd(40)} ${actual}`);
  } else {
    out(`FAIL  ${name.padEnd(40)} expected ${expected}, got ${actual} (make rc ${String(rc)})`);
    failures++;
  }
}

// Each change applies to the same repository in order: the staged case stages the tracked change before it.
await check("clean tree", "publishes");
writeFileSync(join(work, "untracked"), "untracked\n");
await check("an untracked file only", "publishes");
writeFileSync(tracked, "changed\n");
await check("a changed tracked file", "refuses");
await git("add", "tracked");
await check("a staged change", "refuses");

if (failures !== 0) {
  err(`check-jib-push: ${String(failures)} check(s) failed`);
  exit(1);
}
out("check-jib-push: all checks passed");
exit(0);
