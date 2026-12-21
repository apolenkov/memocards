// Regression test: the lint configuration must follow node:test options however they are written.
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

const REJECTED: Record<string, string> = {
  direct: "const opts = { skip: true };",
  "as const": "const opts = { skip: true } as const;",
  satisfies: "const opts = { skip: true } satisfies object;",
  only: "const opts = { only: true };",
  todo: 'const opts = { todo: "later" };',
  spread: "const base = { skip: true };\nconst opts = { ...base };",
  reassigned: "let opts = { skip: false };\nopts = { skip: true };",
  imported: 'import { opts } from "./shared-options.ts";',
  member: "const bag = { opts: { skip: true } };\nconst opts = bag.opts;",
  destructured: "const { opts } = { opts: { skip: true } };",
  alias: "const base = { skip: true };\nconst opts = base;",
  mutated: "const opts = { skip: false };\nopts.skip = true;",
  "computed key": 'const key = "skip";\nconst opts = { [key]: true };',
  "bracket write": 'const opts = { skip: false };\nopts["skip"] = true;',
  "self spread": "const opts: object = { ...opts };",
};

const ACCEPTED: Record<string, string> = {
  timeout: "const opts = { timeout: 1000 };",
  off: "const opts = { skip: false };",
  "false constant": "const disabled = false;\nconst opts = { skip: disabled };",
  "later spread": "const off = { skip: false };\nconst opts = { skip: true, ...off };",
};

function testCall(declaration: string, options: string): string {
  return `import { test } from "node:test";\n${declaration}\nvoid test("probe", ${options}, () => {});\n`;
}

async function reported(code: string): Promise<boolean> {
  const results = await eslint.lintText(code, { filePath: "scripts/check-jib-push.test.ts" });
  return results.some((result) => result.messages.some((message) => message.ruleId === RULE));
}

for (const [name, declaration] of Object.entries(REJECTED)) {
  void test(`rejects ${name}`, async () => {
    assert.equal(await reported(testCall(declaration, "opts")), true);
  });
}

for (const [name, declaration] of Object.entries(ACCEPTED)) {
  void test(`accepts ${name}`, async () => {
    assert.equal(await reported(testCall(declaration, "opts")), false);
  });
}

void test("rejects a spread written in the call", async () => {
  const code = testCall("const opts = { skip: true };", "{ ...opts }");
  assert.equal(await reported(code), true);
});

void test("accepts a local method that is only named test", async () => {
  const code = [
    "const opts = { skip: true };",
    "const matcher = { test: (value: typeof opts) => value.skip };",
    "matcher.test(opts);",
  ].join("\n");
  assert.equal(await reported(code), false);
});

void test("accepts a computed test name and a named callback", async () => {
  const code = testCall(
    'const item = { name: "a" };\nconst body = (): void => {};',
    "{ timeout: 1 }",
  );
  const named = code.replace('"probe"', "item.name").replace("() => {});", "body);");
  assert.equal(await reported(named), false);
});
