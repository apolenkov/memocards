// This public repository is written in English. Russian belongs to the translations listed in ALLOWED and to the
// demo word data. The test walks the tracked files and fails with path and line number on a Cyrillic line outside
// that list; an allowed path whose Cyrillic is gone is an error too, so the list stays short. The test spells its
// Russian sample with escapes, so this file obeys the rule it checks. It runs with the other checks: npm test.
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { capture, makeWork, ROOT } from "../lib/check.ts";

const CYRILLIC = /\p{Script=Cyrillic}/u;

/** A tracked path that may hold Russian, with its reason in one line. */
const ALLOWED: readonly { path: string; reason: string }[] = [
  { path: "README.ru.md", reason: "the Russian translation of README.md" },
  {
    path: "docs/how-it-was-built.ru.md",
    reason: "the Russian translation of docs/how-it-was-built.md",
  },
  { path: "docs/gif/scene.html", reason: "the Russian word shown in the overview animation" },
  {
    path: "src/main/java/org/apolenkov/application/config/seed/DataInitializer.java",
    reason: "demo cards whose answers are Russian words",
  },
  {
    path: "src/main/resources/i18n/messages_ru.properties",
    reason: "the Russian translations of the user interface",
  },
  {
    path: "src/test/java/org/apolenkov/application/config/logging/LogTextTest.java",
    reason: "a Russian sample for the test of log cleaning",
  },
];

const allowedNames = new Set(ALLOWED.map((entry) => entry.path));

/** The 1-based numbers of the lines where the text holds Cyrillic. */
function cyrillicLines(text: string): number[] {
  return text
    .split(/\r?\n/)
    .flatMap((line, index) => (line.search(CYRILLIC) === -1 ? [] : [index + 1]));
}
function readBytes(path: string): Buffer | undefined {
  try {
    return readFileSync(path);
  } catch {
    return undefined; // tracked but missing from the work tree: nothing to read
  }
}
/** The "path:line" places where a named file holds Cyrillic; a zero byte marks a binary file to skip. */
function russianSpots(root: string, names: readonly string[]): string[] {
  const spots: string[] = [];
  for (const name of names) {
    const bytes = readBytes(join(root, name));
    const text = bytes === undefined || bytes.includes(0) ? "" : bytes.toString("utf8");
    for (const line of cyrillicLines(text)) spots.push(`${name}:${String(line)}`);
  }
  return spots;
}
/** The allowed paths whose file no longer holds Cyrillic and whose line can go away. */
function staleAllowed(root: string): string[] {
  return ALLOWED.filter((entry) => {
    const bytes = readBytes(join(root, entry.path));
    return bytes === undefined || cyrillicLines(bytes.toString("utf8")).length === 0;
  }).map((entry) => entry.path);
}

await test("tracked files outside the allowed paths hold no Cyrillic", async () => {
  const tracked = await capture(["git", "ls-files", "-z"], { cwd: ROOT, stderr: "ignore" });
  assert.equal(tracked.rc, 0, `git ls-files failed: ${tracked.stdout}`);
  const names = tracked.stdout.split("\0").filter((name) => name !== "");
  const spots = russianSpots(
    ROOT,
    names.filter((name) => !allowedNames.has(name)),
  );
  const message = `Russian text outside the allowed paths:\n${spots.join("\n")}`;
  assert.deepEqual(spots, [], message);
});

await test("every allowed path still holds Cyrillic", () => {
  assert.deepEqual(staleAllowed(ROOT), []);
});

// "dog" in Russian, spelled with escapes so this file stays English like the rest of the repository.
const RUSSIAN_WORD = "\u0441\u043e\u0431\u0430\u043a\u0430";

await test("a Russian line fails with its path and line number", () => {
  const work = makeWork();
  writeFileSync(join(work, "notes.md"), `decks page\n${RUSSIAN_WORD}\n`);
  assert.deepEqual(russianSpots(work, ["notes.md"]), ["notes.md:2"]);
});

await test("an allowed path without Cyrillic is reported", () => {
  const work = makeWork();
  writeFileSync(join(work, "README.ru.md"), "already English\n");
  assert.ok(staleAllowed(work).includes("README.ru.md"));
});
