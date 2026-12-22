// Regression test: npm commands keep the arguments, the folder of the caller and the exit code.
import assert from "node:assert/strict";
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT, runMerged } from "./check.ts";
import { npmCommand } from "./npm.ts";

const SYNTAX_CHECK = "check:command-shell-syntax";
const TASKS = "tasks with a space.yml";

await test("a relative path is read from the folder of the caller", async () => {
  const work = makeWork();
  writeFileSync(join(work, TASKS), "- name: probe\n  ansible.builtin.command: a || b\n");
  const result = await runMerged([...npmCommand(ROOT, SYNTAX_CHECK), TASKS], { cwd: work });
  assert.equal(result.rc, 1, result.out);
  assert.ok(result.out.includes(TASKS), result.out);
});

await test("a missing file keeps the exit code of the script", async () => {
  const result = await runMerged([...npmCommand(ROOT, SYNTAX_CHECK), "no-such-file.yml"]);
  assert.equal(result.rc, 2, result.out);
});

// The playbook does not exist, so the command stops before it reads an identity even when the refusal is broken.
for (const option of ["--check", "--connection=local", "--diff", "--inventory=staging"]) {
  await test(`${option} that npm kept for itself stops the playbook command`, async () => {
    const command = npmCommand(ROOT, "ansible:playbook").filter((word) => word !== "--");
    const result = await runMerged([...command, "no-such-playbook.yml", option]);
    assert.equal(result.rc, 2, result.out);
    assert.ok(result.out.includes(`npm kept ${option.replace(/=.*/, "")} for itself`), result.out);
  });
}

await test("an option after -- reaches the playbook command", async () => {
  const command = npmCommand(ROOT, "ansible:playbook");
  const result = await runMerged([...command, "no-such-playbook.yml", "--check"]);
  assert.equal(result.rc, 2, result.out);
  assert.match(result.out, /ansible:playbook: no playbook at no-such-playbook\.yml/);
});
