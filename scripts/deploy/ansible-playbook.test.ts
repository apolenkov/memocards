// Regression test: every option reaches ansible-playbook, so a trial run stays a trial run.
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT, runMerged } from "../lib/check.ts";

const TOOL_MODE = 0o755;
const OPTIONS = ["-C", "-e", "app_version=1", "--diff", "--inventory=staging"];

await test("short and long options reach ansible-playbook unchanged", async () => {
  const work = makeWork();
  const log = join(work, "arguments.txt");
  // Stand-ins: age writes a throwaway file instead of decrypting, ansible-playbook records its arguments. Without the
  // ansible one the script would take the real Ansible from uvx or pipx.
  const age =
    '#!/bin/sh\nwhile [ $# -gt 0 ]; do [ "$1" = --output ] && echo "x: y" >"$2"; shift; done\n';
  writeFileSync(join(work, "age"), age, { mode: TOOL_MODE });
  writeFileSync(join(work, "ansible"), "#!/bin/sh\necho stand-in\n", { mode: TOOL_MODE });
  const play = `#!/bin/sh\nprintf '%s\\n' "$@" >'${log}'\n`;
  writeFileSync(join(work, "ansible-playbook"), play, { mode: TOOL_MODE });
  for (const name of ["play.yml", "key.txt", "secrets.age", "hosts.ini"])
    writeFileSync(join(work, name), "throwaway\n");
  const tool = join(ROOT, "scripts/deploy/ansible-playbook.ts");
  const result = await runMerged([process.execPath, tool, join(work, "play.yml"), ...OPTIONS], {
    env: {
      ...process.env,
      PATH: `${work}:${process.env.PATH ?? ""}`,
      AGE_IDENTITY: join(work, "key.txt"),
      MEMOCARDS_SECRETS_AGE: join(work, "secrets.age"),
      MEMOCARDS_INVENTORY: join(work, "hosts.ini"),
    },
  });
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /ansible command: ansible \(stand-in\)/);
  assert.deepEqual(readFileSync(log, "utf8").trim().split("\n").slice(-OPTIONS.length), OPTIONS);
});

await test("there is no npm script for a deploy", () => {
  const { scripts } = JSON.parse(readFileSync(join(ROOT, "package.json"), "utf8")) as {
    scripts: Record<string, string>;
  };
  assert.deepEqual(
    Object.values(scripts).filter((command) => command.includes("scripts/deploy/")),
    [],
  );
});
