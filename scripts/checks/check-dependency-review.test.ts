import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

const workflow = readFileSync(new URL("../../.github/workflows/pr.yml", import.meta.url), "utf8");
/** An expression of GitHub Actions as the workflow file spells it. */
function expression(name: string): string {
  return `\${{ ${name} }}`;
}

const job = workflow.split("\n  test:")[0] ?? "";

await test("manual dependency review requires an existing pull request", () => {
  assert.ok(job.includes("workflow_dispatch:\n    inputs:\n      pr:"));
  assert.ok(job.includes("required: true\n        type: number"));
  assert.ok(job.includes("pull-requests: read"));
  assert.ok(job.includes(`PR_NUMBER: ${expression("github.event.inputs.pr")}`));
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
  assert.ok(review.includes(`BASE_SHA: ${expression("needs.resolve.outputs.base")}`));
  assert.ok(review.includes(`HEAD_SHA: ${expression("needs.resolve.outputs.head")}`));
  assert.ok(review.includes(`base-ref: ${expression("env.BASE_SHA")}`));
  assert.ok(review.includes(`head-ref: ${expression("env.HEAD_SHA")}`));
  assert.ok(review.includes("fail-on-severity: moderate"));
  assert.ok(review.includes("deny-licenses: GPL-3.0, AGPL-3.0"));
});

const suite = readFileSync(new URL("../../.github/workflows/test.yml", import.meta.url), "utf8");
const master = "a".repeat(40);
const pullHead = "b".repeat(40);

function checkoutRefs(source: string, binding: string, revision: string): string[] {
  return source
    .split("uses: actions/checkout@")
    .slice(1)
    .map((step) => {
      const checkout = step.split("\n      - name:")[0] ?? "";
      const ref = checkout.split("\n          ref: ")[1]?.split("\n")[0];
      if (ref === expression("steps.pr.outputs.head") && !source.includes("needs: resolve")) {
        return pullHead;
      }
      return ref === binding ? revision : master;
    });
}

await test("dispatch from master checks a different pull request head in every job", () => {
  const binding = expression("needs.resolve.outputs.head");
  const caller = workflow.split("\n  test:")[1]?.split("\n  docker-compose-validation:")[0] ?? "";
  const revision = caller.includes(`checkout-ref: ${binding}`) ? pullHead : master;
  const refs = [
    ...checkoutRefs(workflow, binding, pullHead),
    ...checkoutRefs(suite, expression("inputs.checkout-ref"), revision),
  ];
  assert.deepEqual(refs, Array<string>(5).fill(pullHead));
  assert.equal(workflow.split("github.rest.pulls.get(").length, 2);
  assert.ok(workflow.includes(`base: ${expression("steps.pr.outputs.base")}`));
  assert.ok(workflow.includes(`head: ${expression("steps.pr.outputs.head")}`));
  for (const name of ["dependency-review", "test", "docker-compose-validation"]) {
    assert.ok(workflow.includes(`\n  ${name}:\n    needs: resolve\n`));
  }
});

await test("coverage verification reports the Gradle source of truth", () => {
  const lines = suite.split("\n");
  const start = lines.findIndex((line) => line.startsWith("      - name: Verify coverage floors"));
  assert.ok(start >= 0);
  const end = lines.findIndex(
    (line, index) => index > start && line !== "" && !line.startsWith("        "),
  );
  assert.ok(end > start);
  const step = lines.slice(start, end).join("\n");
  assert.ok(step.includes("- name: Verify coverage floors from build.gradle.kts\n"));
  assert.ok(
    step.includes(
      "./gradlew jacocoTestCoverageVerification jacocoAllClassesCoverageVerification || {",
    ),
  );
  assert.ok(
    step.includes(
      'echo "::error::Coverage floor not met (see build.gradle.kts for configured thresholds)"',
    ),
  );
  assert.ok(step.includes("Check build/reports/jacoco/test/html/index.html for details"));
  assert.ok(step.includes("exit 1"));
  assert.doesNotMatch(step, /%/);
});
