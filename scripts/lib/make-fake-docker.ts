// Writes the fake docker, df, netstat and ss (see fake-docker.ts for what they answer) for the check scripts that run
// ansible tasks against a fake docker.
//
// makeFakeDocker(DIR) writes DIR/bin/docker, df, netstat and ss and creates DIR/state. Each file in DIR/bin is a small
// executable that runs fake-docker.ts with the same Node.js, so Ansible finds it on PATH like a real program. The caller
// puts DIR/bin first in PATH for the ansible run only and exports FAKE_DIR=DIR/state. Nothing here reaches a real docker.
import { chmodSync, mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const EXECUTABLE_MODE = 0o755;

/** A word quoted for sh. */
function quote(word: string): string {
  return `'${word.replaceAll("'", `'\\''`)}'`;
}

export function makeFakeDocker(dir: string): void {
  mkdirSync(join(dir, "bin"), { recursive: true });
  mkdirSync(join(dir, "state"), { recursive: true });
  const fake = join(import.meta.dirname, "fake-docker.ts");
  for (const tool of ["df", "netstat", "ss", "docker"]) {
    const file = join(dir, "bin", tool);
    writeFileSync(file, `#!/bin/sh\nexec ${quote(process.execPath)} ${quote(fake)} ${tool} "$@"\n`);
    chmodSync(file, EXECUTABLE_MODE);
  }
}
