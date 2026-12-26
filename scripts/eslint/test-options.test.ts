// Regression test: node:test options must be inline literals without only, skip and todo.
import assert from "node:assert/strict";
import { test } from "node:test";

import { ESLint } from "eslint";

const RULE = "local/test-options";
// One path is linted with many sources, so the typed program has to follow each text, also in CI.
const eslint = new ESLint({
  overrideConfig: {
    languageOptions: { parserOptions: { disallowAutomaticSingleRunInference: true } },
  },
});

const IMPORT = 'import { test } from "node:test";';
const BODY = "() => {}";

function probe(options: string, declaration = ""): string {
  return [IMPORT, declaration, `void test("probe", ${options}, ${BODY});`].join("\n");
}

const REJECTED: Record<string, string> = {
  "a const": probe("opts", "const opts = { skip: true };"),
  "as const": probe("opts", "const opts = { skip: true } as const;"),
  only: probe("opts", "const opts = { only: true };"),
  todo: probe("opts", 'const opts = { todo: "later" };'),
  "a spread const": probe("opts", "const base = { skip: true };\nconst opts = { ...base };"),
  "a spread in the call": probe("{ ...opts }", "const opts = { skip: true };"),
  "a reassigned let": probe("opts", "let opts = { skip: false };\nopts = { skip: true };"),
  "an import": probe("opts", 'import { opts } from "./shared-options.ts";'),
  "a member": probe("bag.opts", "const bag = { opts: { skip: true } };"),
  destructuring: probe("opts", "const { opts } = { opts: { skip: true } };"),
  "an alias": probe("opts", "const base = { skip: true };\nconst opts = base;"),
  "an alias write": probe(
    "opts",
    "const opts = { skip: false };\nconst alias = opts;\nalias.skip = true;",
  ),
  "a harmless const": probe("opts", "const opts = { timeout: 1000 };"),
  "a false const": probe("opts", "const opts = { skip: false };"),
  "a call result": probe("make()", "const make = () => ({ timeout: 1 });"),
  "inline skip": probe("{ skip: true }"),
  "inline false skip": probe("{ skip: false }"),
  "inline shorthand": probe("{ skip }", "const skip = true;"),
  "a quoted key": probe('{ "only": true }'),
  "a computed key": probe("{ [key]: 1 }", 'const key = "skip";'),
  "options first": `${IMPORT}\nconst opts = { skip: true };\nvoid test(opts, ${BODY});`,
  "spread arguments": `${IMPORT}\nconst list = ["p", ${BODY}] as const;\nvoid test(...list);`,
  "a renamed import": 'import { test as run } from "node:test";\nvoid run("p", { skip: true });',
  "a default import": 'import run from "node:test";\nvoid run.it("p", { skip: true });',
  "a namespace import": 'import * as nt from "node:test";\nvoid nt.describe("p", { skip: true });',
  "a modifier call": `${IMPORT}\nvoid test.only("p", ${BODY});`,
  "an imported skip": 'import { skip } from "node:test";\nvoid skip("p");',
  "a stored function": `${IMPORT}\nconst run = test;\nvoid run("p", { skip: true });`,
  "a dynamic import": 'const { test } = await import("node:test");\nvoid test("p");',
  "a subtest": `${IMPORT}\nvoid test("p", async (t) => { await t.test("s", { skip: true }); });`,
  "a subtest in a named callback": [
    'import { test, type TestContext } from "node:test";',
    'async function body(t: TestContext): Promise<void> { await t.test("s", { skip: true }); }',
    'void test("p", body);',
  ].join("\n"),
  "a method named test with a variable": [
    "const opts = { skip: true };",
    "const matcher = { test: (value: typeof opts) => value.skip };",
    "matcher.test(opts);",
  ].join("\n"),
  "a modifier on any object":
    'declare const t: { it: { only: (name: string) => void } };\nt.it.only("p");',
  "a computed modifier": `${IMPORT}\nconst mode = "skip";\nvoid test[mode]("p", ${BODY});`,
  "a computed modifier on a renamed import":
    'import { test as run } from "node:test";\nconst mode = "skip";\nvoid run[mode]("p");',
  "a computed method of a context": `${IMPORT}\nvoid test("p", async (t) => { await t["test"]("s"); });`,
};

const ACCEPTED: Record<string, string> = {
  "no options": `${IMPORT}\nvoid test("p", ${BODY});`,
  "an inline literal": probe("{ timeout: 1000 }"),
  "a computed name": `${IMPORT}\nconst item = { name: "a" };\nvoid test(item.name, ${BODY});`,
  "a named callback": `${IMPORT}\nconst body = (): void => {};\nvoid test("p", body);`,
  "a subtest": `${IMPORT}\nvoid test("p", async (t) => { await t.test("s", ${BODY}); });`,
  "a local function named test": [
    "const test = (options: { skip: boolean }): boolean => options.skip;",
    "const opts = { skip: true };",
    "test(opts);",
    "test({ skip: true });",
  ].join("\n"),
  "a regular expression test": 'const found = /a/.test("abc");\nString(found);',
  "computed access elsewhere": "const list = [1];\nString(list[0]);",
  "other node:test tools": 'import { mock } from "node:test";\nconst spy = mock.fn();\nspy();',
};

async function reported(code: string): Promise<boolean> {
  const results = await eslint.lintText(code, {
    filePath: "scripts/checks/check-local-image-cleanup.test.ts",
  });
  for (const result of results) {
    assert.equal(result.fatalErrorCount, 0, "Unable to parse fixture");
  }
  return results.some((result) => result.messages.some((message) => message.ruleId === RULE));
}

for (const [name, code] of Object.entries(REJECTED)) {
  void test(`rejects ${name}`, async () => {
    assert.equal(await reported(code), true);
  });
}

for (const [name, code] of Object.entries(ACCEPTED)) {
  void test(`accepts ${name}`, async () => {
    assert.equal(await reported(code), false);
  });
}

await test("a fatal parse failure cannot be treated as accepted syntax", async () => {
  await assert.rejects(reported("const ="), /Unable to parse fixture/);
});
