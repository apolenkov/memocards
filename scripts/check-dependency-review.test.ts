import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

const workflow = readFileSync(new URL("../.github/workflows/pr.yml", import.meta.url), "utf8");
const job = workflow.split("\n  test:")[0] ?? "";

await test("manual dependency review requires an existing pull request", () => {
  assert.ok(job.includes("workflow_dispatch:\n    inputs:\n      pr:"));
  assert.ok(job.includes("required: true\n        type: number"));
  assert.ok(job.includes("pull-requests: read"));
  assert.ok(job.includes("PR_NUMBER: ${{ github.event.inputs.pr }}"));
  assert.ok(job.includes("const number = Number(process.env.PR_NUMBER)"));
  assert.ok(
    job.includes("if (!Number.isSafeInteger(number) || number <= 0) {\n              throw"),
  );
  assert.ok(job.includes("await github.rest.pulls.get("));
  assert.ok(job.includes("pull_number: number"));
});

await test("dependency review compares both pull request revisions", () => {
  const [lookup = "", review = ""] = job.split("uses: actions/dependency-review-action@");
  assert.ok(lookup.includes('core.setOutput("base", data.base.sha)'));
  assert.ok(lookup.includes('core.setOutput("head", data.head.sha)'));
  assert.ok(review.includes("BASE_SHA: ${{ steps.pr.outputs.base }}"));
  assert.ok(review.includes("HEAD_SHA: ${{ steps.pr.outputs.head }}"));
  assert.ok(review.includes("base-ref: ${{ env.BASE_SHA }}"));
  assert.ok(review.includes("head-ref: ${{ env.HEAD_SHA }}"));
  assert.ok(review.includes("fail-on-severity: moderate"));
  assert.ok(review.includes("deny-licenses: GPL-3.0, AGPL-3.0"));
});
