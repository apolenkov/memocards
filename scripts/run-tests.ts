// Guard the Node test runner's machine summary; a skip is not a successful check.
import { pipeline } from "node:stream/promises";
import { type EventData, run } from "node:test";
import { spec } from "node:test/reporters";

const MIN_TESTS = 85;
const result: { summary?: EventData.TestSummary } = {};
const runner = run({ globPatterns: ["scripts/**/*.test.ts"], concurrency: true });
runner.on("test:summary", (summary) => {
  if (summary.file === undefined) result.summary = summary;
});
await pipeline(runner, spec(), process.stdout, { end: false });

function failure(summary: EventData.TestSummary | undefined): string | undefined {
  if (!summary) return "Missing test summary";
  const { tests, failed, cancelled, skipped, todo, passed } = summary.counts;
  if (failed + cancelled + skipped + todo > 0 || !summary.success) {
    return "Found forbidden test results (failures, cancellations, skips or todo tests)";
  }
  if (tests < MIN_TESTS || passed !== tests) return "Successful test count below required floor";
  return undefined;
}

const message = failure(result.summary);
if (message !== undefined) {
  console.error(message);
  process.exitCode = 1;
}
