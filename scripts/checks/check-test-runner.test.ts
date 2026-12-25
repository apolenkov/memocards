// The npm test entry point must translate machine test counts into the exit status.
import assert from "node:assert/strict";
import { copyFileSync, existsSync, mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT, runMerged } from "../lib/check.ts";

const RUNNER = "scripts/run-tests.ts";
const MANY = 100;
const IMPORT = 'import { test } from "node:test";\n';
const SUCCESS = `for (let i = 0; i < ${String(MANY)}; i++) test(String(i), () => {});\n`;

function fixture(code: string): Promise<{ rc: number; out: string }> {
  const dir = makeWork();
  mkdirSync(join(dir, "scripts"));
  copyFileSync(join(ROOT, "package.json"), join(dir, "package.json"));
  if (existsSync(join(ROOT, RUNNER))) copyFileSync(join(ROOT, RUNNER), join(dir, RUNNER));
  writeFileSync(join(dir, "scripts", "fixture.test.ts"), IMPORT + code);
  return runMerged(["npm", "test"], {
    cwd: dir,
    env: { ...process.env, NODE_TEST_CONTEXT: undefined },
  });
}

await test("a skipped test fails the npm test command", async () => {
  const result = await fixture(SUCCESS + 'test("missing", (t) => { t.skip("reason"); });');
  assert.notEqual(result.rc, 0, result.out);
  assert.match(result.out, /forbidden test results/);
});

await test("a todo fails the npm test command", async () => {
  const result = await fixture(SUCCESS + 'test("future", { todo: true }, () => {});');
  assert.notEqual(result.rc, 0, result.out);
  assert.match(result.out, /forbidden test results/);
});

await test("a reduced positive test count fails the npm test command", async () => {
  const result = await fixture('test("one", () => {});');
  assert.notEqual(result.rc, 0, result.out);
  assert.match(result.out, /test count below/);
});

await test("a failed test still fails the npm test command", async () => {
  const result = await fixture(SUCCESS + 'test("bad", () => { throw Error("boom"); });');
  assert.notEqual(result.rc, 0, result.out);
  assert.match(result.out, /boom/);
});

await test("a complete successful run passes the npm test command", async () => {
  const result = await fixture(SUCCESS);
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /pass 100/);
});
