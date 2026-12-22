// Regression test: npm commands keep the arguments, the folder of the caller and the exit code.
import assert from "node:assert/strict";
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT, runMerged } from "./check.ts";

// The syntax check from any folder, without the lines npm prints before the output.
const SYNTAX_CHECK = [
  ...["npm", "--prefix", ROOT, "run", "--silent"],
  ...["check:command-shell-syntax", "--"],
];
const TASKS = "tasks with a space.yml";

await test("a relative path is read from the folder of the caller", async () => {
  const work = makeWork();
  writeFileSync(join(work, TASKS), "- name: probe\n  ansible.builtin.command: a || b\n");
  const result = await runMerged([...SYNTAX_CHECK, TASKS], { cwd: work });
  assert.equal(result.rc, 1, result.out);
  assert.ok(result.out.includes(TASKS), result.out);
});

await test("a missing file keeps the exit code of the script", async () => {
  const result = await runMerged([...SYNTAX_CHECK, "no-such-file.yml"]);
  assert.equal(result.rc, 2, result.out);
});
