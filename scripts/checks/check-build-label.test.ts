import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT } from "../lib/check.ts";

const SHORT_SHA_LENGTH = 7;
const UNKNOWN = "sha=unknown\nbuiltAt=unknown\nstate=unknown\n";
const fixtureEnv = Object.fromEntries(
  Object.entries(process.env).filter(([name]) => !name.startsWith("GIT_")),
);

function git(root: string, ...args: string[]): string {
  return execFileSync("git", ["-C", root, ...args], { encoding: "utf8", env: fixtureEnv }).trim();
}

function fixture(): { work: string; root: string; sha: string } {
  const work = makeWork();
  const root = join(work, "checkout");
  mkdirSync(root);
  git(root, "init", "--quiet");
  writeFileSync(join(root, "sample.txt"), "sample");
  git(root, "add", "sample.txt");
  git(
    root,
    "-c",
    "user.name=Fixture",
    "-c",
    "user.email=fixture@example.invalid",
    "commit",
    "--quiet",
    "-m",
    "fixture",
  );
  return { work, root, sha: git(root, "rev-parse", "HEAD").slice(0, SHORT_SHA_LENGTH) };
}

function build(root: string, work: string, env = process.env): string {
  const output = join(work, "label.properties");
  execFileSync(process.execPath, [join(ROOT, "scripts/build-label.ts"), root, output], { env });
  return readFileSync(output, "utf8");
}

function assertLabel({ work, root, sha }: ReturnType<typeof fixture>, state: string): void {
  const before = Date.now();
  const [shaLine, dateLine, stateLine, end] = build(root, work).split("\n");
  assert.equal(shaLine, `sha=${sha}`);
  assert.equal(stateLine, `state=${state}`);
  assert.equal(end, "");
  assert.ok(dateLine);
  assert.ok(dateLine.startsWith("builtAt="));
  const timestamp = Date.parse(dateLine.slice("builtAt=".length));
  assert.ok(timestamp >= before && timestamp <= Date.now());
}

await test("a clean source checkout records its short revision and actual build time", () => {
  assertLabel(fixture(), "clean");
});

await test("modified, untracked and hidden files cannot be mistaken for a clean build", () => {
  const checkout = fixture();
  const { root } = checkout;
  writeFileSync(join(root, "sample.txt"), "modified");
  assertLabel(checkout, "dirty");
  git(root, "restore", "sample.txt");
  writeFileSync(join(root, "extra.txt"), "untracked");
  assertLabel(checkout, "dirty");
  git(root, "add", "extra.txt");
  assertLabel(checkout, "dirty");
  const hidden = fixture();
  git(hidden.root, "update-index", "--assume-unchanged", "sample.txt");
  writeFileSync(join(hidden.root, "sample.txt"), "hidden");
  assertLabel(hidden, "dirty");
  const skipped = fixture();
  git(skipped.root, "update-index", "--skip-worktree", "sample.txt");
  assertLabel(skipped, "dirty");
});

await test("a source archive without its own Git checkout uses the honest fallback", () => {
  const work = makeWork();
  assert.equal(build(work, work), UNKNOWN);
  const { root } = fixture();
  const archive = join(root, "archive");
  mkdirSync(archive);
  assert.equal(build(archive, work), UNKNOWN);
});

await test("a checkout without the Git executable still generates the fallback", () => {
  const { work, root } = fixture();
  assert.equal(build(root, work, { ...process.env, PATH: work }), UNKNOWN);
});

await test("inherited Git context cannot replace the source checkout metadata", () => {
  const { work, root, sha } = fixture();
  const other = fixture();
  writeFileSync(join(other.root, "sample.txt"), "different checkout");
  const text = build(root, work, {
    ...process.env,
    GIT_DIR: join(other.root, ".git"),
    GIT_WORK_TREE: other.root,
  });
  assert.ok(text.startsWith(`sha=${sha}\n`));
  assert.ok(text.endsWith("state=clean\n"));
});
