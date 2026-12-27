import { spawnSync } from "node:child_process";
import { mkdirSync, realpathSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";

const GIT_TIMEOUT_MS = 5_000;
const SHORT_SHA_LENGTH = 7;
const UNKNOWN = "sha=unknown\nbuiltAt=unknown\nstate=unknown\n";

// Only the selected checkout may supply build metadata, even when invoked by Git.
const gitEnv = Object.fromEntries(
  Object.entries(process.env).filter(([name]) => !name.startsWith("GIT_")),
);

function git(root: string, args: readonly string[]): string | undefined {
  const result = spawnSync("git", args, {
    cwd: root,
    encoding: "utf8",
    env: gitEnv,
    timeout: GIT_TIMEOUT_MS,
  });
  return result.status === 0 ? result.stdout.trim() : undefined;
}

function isRepository(root: string): boolean {
  const top = git(root, ["rev-parse", "--show-toplevel"]);
  return top !== undefined && realpathSync(top) === realpathSync(root);
}

function label(root: string): string {
  if (!isRepository(root)) return UNKNOWN;
  const sha = git(root, ["rev-parse", "--verify", "HEAD"]);
  if (!sha || !/^(?:[a-f0-9]{40}|[a-f0-9]{64})$/u.test(sha)) return UNKNOWN;
  const status = git(root, ["status", "--porcelain=v1", "--untracked-files=normal"]);
  const flags = git(root, ["ls-files", "-v"]);
  if (status === undefined || flags === undefined) return UNKNOWN;
  const dirty = status.length > 0 || /^(?:[a-z]|S) /mu.test(flags);
  return `sha=${sha.slice(0, SHORT_SHA_LENGTH)}\nbuiltAt=${new Date().toISOString()}\nstate=${dirty ? "dirty" : "clean"}\n`;
}

const [root, output] = process.argv.slice(2);
if (!root || !output) throw new Error("Supply the project root and the output file");
mkdirSync(dirname(output), { recursive: true });
writeFileSync(output, label(root));
