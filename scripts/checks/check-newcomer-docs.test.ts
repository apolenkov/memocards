// Independent acceptance checks for the documented newcomer path.
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { ROOT } from "../lib/check.ts";

function text(path: string): string {
  return readFileSync(join(ROOT, path), "utf8");
}

await test("the first demo command follows clone and cd, with prerequisites stated", () => {
  const readme = text("README.md");
  const demo = readme.slice(
    readme.indexOf("## Getting started"),
    readme.indexOf("### Development"),
  );
  assert.match(demo, /git clone[^\n]+\ncd memocards\nmake demo/u);
  for (const command of ["make", "curl", "lsof", "Node.js", ".nvmrc"]) {
    assert.ok(demo.includes(command), command);
  }
});

await test("the learner walkthrough finishes the session before Repeat hard", () => {
  assert.match(
    text("docs/architecture/testing-strategy.md"),
    /answer (?:all )?remaining cards[^\n]*Know/u,
  );
});

await test("the shared coding standard is linked from the contributor path", () => {
  assert.match(text("docs/CONTRIBUTING.md"), /\]\(\.\.\/standards\/README\.md\)/u);
});

await test("the ADR index is at the shared standard path and links every decision", () => {
  assert.ok(!existsSync(join(ROOT, "docs/architecture/adr")));
  const index = text("docs/adr/README.md");
  const links = [...index.matchAll(/\]\(([^)]+\.md)\)/gu)];
  assert.equal(links.length, 3);
  for (const link of links) assert.ok(existsSync(join(ROOT, "docs/adr", link[1] ?? "")));
});

await test("the illustrated answer and initial English Basics cards use Spanish translations", () => {
  assert.match(text("docs/gif/scene.html"), /id="ansTrans">perro</u);
  assert.match(text("README.md"), /English Basics[^\n]*English[^\n]*Spanish/u);
  const seed = text("src/main/java/org/apolenkov/application/config/seed/DataInitializer.java");
  assert.match(seed, /"Dog", "Perro"/u);
  assert.match(seed, /"Apple", "Manzana"/u);
});

await test("the daily new card limit states its deck and server-day scope", () => {
  assert.match(text("README.md"), /10 new cards per deck per server day/u);
});

await test("the monitoring log commands include the infrastructure Compose file and project", () => {
  const runbook = text("docs/architecture/operations-runbooks.md");
  assert.match(runbook, /docker compose -p memocards-prod/u);
  assert.ok(runbook.includes("-f docker-compose.infrastructure.yml"));
  assert.doesNotMatch(runbook, /docker compose logs (?:prometheus|promtail|loki)/u);
});

await test("the restore runbook says how to use and revert the restored volume", () => {
  const restore = text("docs/architecture/data-lifecycle.md");
  assert.match(restore, /restored_data:\/var\/lib\/postgresql\/data/u);
  assert.match(restore, /external: true/u);
  assert.match(restore, /rollback/i);
  assert.match(restore, /without the restore override/u);
});
