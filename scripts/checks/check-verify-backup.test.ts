// Regression test of roles/backup/templates/verify-backup.sh.j2: a backup whose archive cannot be read fails the
// check. docker and pg_restore are fakes, bash and gzip are real, so no container and no database are needed.
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { gzipSync } from "node:zlib";

import { makeWork, ROOT, runMerged } from "../lib/check.ts";

const TEMPLATE = "infrastructure/ansible/roles/backup/templates/verify-backup.sh.j2";
const EXECUTABLE_MODE = 0o755;
/** Larger than a pipe buffer, so a reader that stops early would break the pipeline. */
const PAYLOAD_BYTES = 1_048_576;

const FAKE_DOCKER = `#!/bin/sh
case "$1" in
  ps) echo memocards-postgres-prod ;;
  exec)
    [ "$2" = -i ] && [ "$3" = memocards-postgres-prod ] || exit 64
    shift 3
    exec "$@"
    ;;
  *) exit 64 ;;
esac
`;
// Like the real one with --list and no file name: reads the start of a custom format archive from standard input.
const FAKE_PG_RESTORE = `#!/bin/sh
[ "$*" = --list ] || exit 64
[ "$(head -c 5)" = PGDMP ] || exit 1
`;

const work = makeWork();
const script = join(work, "verify-backup.sh");
writeFileSync(
  script,
  readFileSync(join(ROOT, TEMPLATE), "utf8")
    .replaceAll("{{ db_name }}", "memocards")
    .replaceAll("{{ db_user }}", "memocards_user"),
);
writeFileSync(join(work, "docker"), FAKE_DOCKER, { mode: EXECUTABLE_MODE });
writeFileSync(join(work, "pg_restore"), FAKE_PG_RESTORE, { mode: EXECUTABLE_MODE });

function verify(content: Buffer): Promise<{ rc: number; out: string }> {
  const backup = join(work, "backup.sql.gz");
  writeFileSync(backup, content);
  return runMerged(["bash", script, backup], {
    env: { ...process.env, PATH: `${work}:${String(process.env.PATH)}` },
  });
}

const intact = gzipSync(Buffer.concat([Buffer.from("PGDMP"), randomBytes(PAYLOAD_BYTES)]));
const broken: readonly (readonly [name: string, content: Buffer])[] = [
  ["a file that is not gzip", Buffer.from("not a backup")],
  ["a truncated archive", intact.subarray(0, intact.length / 2)],
  ["gzip without a PostgreSQL archive inside", gzipSync("plain text")],
];

await test("verify-backup accepts an intact archive", async () => {
  const result = await verify(intact);
  assert.equal(result.rc, 0, result.out);
  assert.match(result.out, /Backup file is valid/);
});

for (const [name, content] of broken) {
  await test(`verify-backup rejects ${name}`, async () => {
    const result = await verify(content);
    assert.equal(result.rc, 1, result.out);
    assert.match(result.out, /cannot read the archive/);
  });
}
