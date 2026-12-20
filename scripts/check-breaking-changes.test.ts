import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

const workflow = readFileSync(
  new URL("../.github/workflows/breaking-changes.yml", import.meta.url),
  "utf8",
);
const steps = workflow.split("      - name: ");

function step(name: string): string {
  const found = steps.find((part) => part.startsWith(name));
  assert.ok(found, `Missing step: ${name}`);
  return found;
}

await test("manual checks require a valid, existing pull request before checkout", () => {
  assert.ok(workflow.includes("workflow_dispatch:\n    inputs:\n      pr:"));
  assert.ok(workflow.includes("required: true\n        type: number"));
  const lookup = step("Resolve pull request");
  assert.ok(lookup.includes("PR_NUMBER: ${{ inputs.pr }}"));
  assert.ok(lookup.includes("!Number.isSafeInteger(number) || number <= 0"));
  assert.ok(lookup.includes("await github.rest.pulls.get("));
  assert.ok(lookup.includes("pull_number: number"));
  assert.ok(lookup.includes('core.setOutput("base", data.base.sha)'));
  assert.ok(lookup.includes('core.setOutput("head", data.head.sha)'));
  assert.ok(workflow.indexOf(lookup) < workflow.indexOf(step("Checkout")));
});

await test("checkout follows the selected pull request with full history", () => {
  const checkout = step("Checkout");
  assert.ok(checkout.includes("ref: refs/pull/${{ inputs.pr }}/head"));
  assert.ok(checkout.includes("fetch-depth: 0"));
  assert.ok(checkout.includes("persist-credentials: false"));
});

await test("only subjects since the pull request merge base are checked", () => {
  const check = step("Check for breaking changes markers");
  assert.ok(check.includes("BASE_SHA: ${{ steps.pr.outputs.base }}"));
  assert.ok(check.includes("HEAD_SHA: ${{ steps.pr.outputs.head }}"));
  assert.ok(check.includes('git rev-parse HEAD)" != "$HEAD_SHA"'));
  assert.ok(check.includes('BASE=$(git merge-base "$BASE_SHA" HEAD)'));
  assert.ok(check.includes('COMMITS=$(git log "$BASE..HEAD" --format=%s)'));
  for (const part of steps) {
    const run = part.split("run:").at(1);
    assert.ok(!run?.includes("${{"));
  }
});
