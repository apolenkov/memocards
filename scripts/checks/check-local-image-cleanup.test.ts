// Execute the real Makefile target against a fake local Docker inventory.
import assert from "node:assert/strict";
import { copyFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { test } from "node:test";

import { makeWork, ROOT, runMerged } from "../lib/check.ts";

const REPO = "ghcr.io/apolenkov/memocards";
const id = (letter: string): string => `sha256:${letter.repeat(64)}`;
const OLD = id("d");
const THIRD = id("c");
const OLDER = id("e");
const OLDEST = id("f");
const EXECUTABLE = 0o755;
// The listing is deliberately shuffled for the new timestamp format. The old
// ID-only listing also contains two rows for the newest image.
const LISTING = (
  [
    ["2026-01-02", OLD, "v1"],
    ["2026-01-05", id("a"), "latest"],
    ["2026-01-03", THIRD, "v2"],
    ["2026-01-05", id("a"), "v4"],
    ["2026-01-04", id("b"), "v3"],
  ] as const
).map(([date, image, tag]) => `${date} 00:00:00 +0000 UTC|${image}|${REPO}|${tag}`);

const EXTRA_LISTING = [
  `2026-01-01 00:00:00 +0000 UTC|${OLDER}|${REPO}|v0`,
  `2025-12-31 00:00:00 +0000 UTC|${OLDEST}|${REPO}|archive`,
];

const FAKE_DOCKER = `#!/bin/sh
printf '%s\\n' "$*" >> calls
case "$1 $2" in
  'image inspect')
    [ "$4" = '{{.Id}}' ] || exit 64
    case "$5" in
      '${REPO}:v1') if [ "\${FAKE_CHANGED:-0}" = 1 ]; then echo '${OLDER}'; else echo '${OLD}'; fi ;;
      '${REPO}:v0') echo '${OLDER}' ;;
      '${REPO}:archive') echo '${OLDEST}' ;;
      *) exit 64 ;;
    esac ;;
  'image rm')
    [ "$3" = '--no-prune' ] || exit 64
    case "$4" in
      '${REPO}:v1')
        if [ "\${FAKE_IN_USE:-0}" = 1 ]; then echo "image is in use by foreign container" >&2; exit 8; fi
        [ "\${FAKE_REMOVE_FAIL:-0}" = 0 ] || exit 7
        /bin/rm -f project-old-tag ;;
      '${REPO}:v0') /bin/rm -f project-older-tag ;;
      '${REPO}:archive') /bin/rm -f project-oldest-tag ;;
      *) exit 64 ;;
    esac ;;
  *)
    case "$1" in
      images)
        [ "\${FAKE_LIST_FAIL:-0}" = 0 ] || exit 6
        [ "\${FAKE_EMPTY:-0}" = 0 ] || exit 0
        case "$*" in
          *'{{.CreatedAt}}|{{.ID}}|{{.Repository}}|{{.Tag}}'*)
            printf '%s\\n' '${LISTING.join("' '")}'
            if [ "\${FAKE_FOREIGN:-0}" = 1 ]; then printf '%s\\n' '2026-01-02 00:00:00 +0000 UTC|${OLD}|synthetic/foreign|v1'; fi
            if [ "\${FAKE_EXTRA:-0}" = 1 ]; then printf '%s\\n' '${EXTRA_LISTING.join("' '")}'; fi ;;
          *) printf '%s\\n' '${id("a")}' '${id("a")}' '${id("b")}' '${THIRD}' '${OLD}' ;;
        esac ;;
      rmi)
        if [ "\${FAKE_IN_USE:-0}" = 1 ]; then echo "image is in use by foreign container" >&2; exit 8; fi ;
    [ "\${FAKE_REMOVE_FAIL:-0}" = 0 ] || exit 7
        for value in "$@"; do
          case "$value" in
            '${THIRD}') /bin/rm -f third-project-tag ;;
            '${OLD}') /bin/rm -f project-old-tag foreign-tag ;;
          esac
        done ;;
      *) exit 64 ;;
    esac ;;
esac
`;

interface CleanupResult {
  readonly work: string;
  readonly rc: number;
  readonly out: string;
  readonly calls: string;
}

function fixture(): string {
  const work = makeWork();
  copyFileSync(join(ROOT, "Makefile"), join(work, "Makefile"));
  copyFileSync(join(ROOT, "package.json"), join(work, "package.json"));
  mkdirSync(join(work, "scripts", "lib"), { recursive: true });
  for (const path of ["scripts/lib/check.ts", "scripts/trim-local-images.ts"]) {
    if (existsSync(join(ROOT, path))) copyFileSync(join(ROOT, path), join(work, path));
  }
  for (const name of [
    "project-old-tag",
    "foreign-tag",
    "third-project-tag",
    "foreign-running-container",
    "project-older-tag",
    "project-oldest-tag",
  ]) {
    writeFileSync(join(work, name), "");
  }
  writeFileSync(join(work, "docker"), FAKE_DOCKER, { mode: EXECUTABLE });
  return work;
}

function runCleanup(work: string, env: NodeJS.ProcessEnv = {}): ReturnType<typeof runMerged> {
  return runMerged(["make", "docker-clean"], {
    cwd: work,
    env: { PATH: `${work}:${dirname(process.execPath)}:/usr/bin:/bin`, ...env },
  });
}

async function cleanup(env: NodeJS.ProcessEnv = {}): Promise<CleanupResult> {
  const work = fixture();
  const result = await runCleanup(work, env);
  return { ...result, work, calls: readFileSync(join(work, "calls"), "utf8") };
}

function preserved(result: CleanupResult): void {
  assert.ok(existsSync(join(result.work, "foreign-tag")));
  assert.ok(existsSync(join(result.work, "third-project-tag")));
  assert.ok(existsSync(join(result.work, "foreign-running-container")));
}

await test("docker-clean keeps three distinct newest IDs and removes only the old project tag", async () => {
  const result = await cleanup();
  assert.equal(result.rc, 0, result.out);
  preserved(result);
  assert.equal(existsSync(join(result.work, "project-old-tag")), false);
  assert.ok(result.calls.split("\n").includes(`image rm --no-prune ${REPO}:v1`));
});

await test("docker-clean fails closed when the image list fails", async () => {
  const result = await cleanup({ FAKE_LIST_FAIL: "1" });
  assert.notEqual(result.rc, 0);
  assert.doesNotMatch(result.calls, /(?:image rm|rmi)/u);
  assert.doesNotMatch(result.out, /Cleanup completed!/u);
});

await test("docker-clean rejects a foreign repository row before removing any tag", async () => {
  const result = await cleanup({ FAKE_FOREIGN: "1" });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /Unexpected Docker image listing/u);
  assert.doesNotMatch(result.calls, /(?:image rm|rmi)/u);
  assert.ok(existsSync(join(result.work, "project-old-tag")));
  preserved(result);
});

await test("docker-clean reports a refused image removal", async () => {
  const result = await cleanup({ FAKE_REMOVE_FAIL: "1" });
  assert.notEqual(result.rc, 0);
  preserved(result);
  assert.ok(existsSync(join(result.work, "project-old-tag")));
  assert.doesNotMatch(result.out, /Cleanup completed!/u);
});

await test("docker-clean has nothing to do with an empty image list", async () => {
  const result = await cleanup({ FAKE_EMPTY: "1" });
  assert.equal(result.rc, 0, result.out);
  assert.doesNotMatch(result.calls, /(?:image rm|rmi)/u);
  preserved(result);
});

await test("docker-clean refuses to remove a tag that has moved to another image", async () => {
  const result = await cleanup({ FAKE_CHANGED: "1" });
  assert.notEqual(result.rc, 0);
  assert.doesNotMatch(result.calls, /(?:image rm|rmi)/u);
  assert.ok(existsSync(join(result.work, "project-old-tag")));
  preserved(result);
});

await test("docker-clean preserves an unrelated running container when removal is refused", async () => {
  const result = await cleanup({ FAKE_IN_USE: "1" });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /image is in use by foreign container/u);
  assert.doesNotMatch(result.out, /Cleanup completed!/u);
  assert.ok(result.calls.split("\n").includes(`image rm --no-prune ${REPO}:v1`));
  assert.doesNotMatch(
    result.calls,
    /^(?:rmi|container|system prune|image prune)\b|^image rm .*?(?:--force|-f)(?:\s|$)/mu,
  );
  assert.ok(existsSync(join(result.work, "project-old-tag")));
  preserved(result);
});

await test("docker-clean continues after an in-use image but reports failure", async () => {
  const result = await cleanup({ FAKE_EXTRA: "1", FAKE_IN_USE: "1" });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /image is in use by foreign container/u);
  assert.doesNotMatch(result.out, /Cleanup completed!/u);
  assert.deepEqual(
    result.calls.split("\n").filter((call) => call.startsWith("image rm")),
    [
      `image rm --no-prune ${REPO}:v1`,
      `image rm --no-prune ${REPO}:v0`,
      `image rm --no-prune ${REPO}:archive`,
    ],
  );
  assert.ok(existsSync(join(result.work, "project-old-tag")));
  assert.equal(existsSync(join(result.work, "project-older-tag")), false);
  assert.equal(existsSync(join(result.work, "project-oldest-tag")), false);
  preserved(result);
});

await test("docker-clean still stops on a moved tag before any other removal", async () => {
  const result = await cleanup({ FAKE_EXTRA: "1", FAKE_CHANGED: "1" });
  assert.notEqual(result.rc, 0);
  assert.match(result.out, /Image tag changed during cleanup/u);
  assert.doesNotMatch(result.calls, /(?:image rm|rmi)/u);
  for (const name of ["project-old-tag", "project-older-tag", "project-oldest-tag"]) {
    assert.ok(existsSync(join(result.work, name)));
  }
  preserved(result);
});

await test("docker-clean requires the named package entry before touching Docker", async () => {
  const work = fixture();
  writeFileSync(join(work, "package.json"), JSON.stringify({ scripts: {} }));
  const result = await runCleanup(work);
  assert.notEqual(result.rc, 0);
  assert.equal(existsSync(join(work, "calls")), false);
  assert.doesNotMatch(result.out, /Cleanup completed!/u);
});
