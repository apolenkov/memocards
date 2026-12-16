// The ok/FAIL lines of the check scripts that run plays against the fake docker: monitoring, rollback and deploy flow.
// Texts are fixed strings (grep -F); expectCount takes a regular expression, as grep -c does.
import { join } from "node:path";
import { existsSync } from "node:fs";
import { catText, err, exit, lines, out, readOr, tailFileToStderr } from "./lib-check.ts";

export class Checks {
  failures = 0;
  /** The output of the last play, on one line. */
  output = "";
  /** The exit status of the last play. */
  rc = 0;
  readonly fakeDir: string;
  readonly lastRunLog: string;

  constructor(fakeDir: string, lastRunLog = "") {
    this.fakeDir = fakeDir;
    this.lastRunLog = lastRunLog;
  }

  ok(name: string): void {
    out(`ok    ${name}`);
  }
  bad(name: string): void {
    out(`FAIL  ${name}`);
    this.failures++;
  }
  check(passed: boolean, name: string, failure = name): void {
    if (passed) this.ok(name);
    else this.bad(failure);
  }
  rcIs(name: string, want: 0 | "fail"): void {
    if ((want === 0) === (this.rc === 0)) {
      this.ok(name);
      return;
    }
    this.bad(`${name} (play rc ${String(this.rc)}, wanted ${String(want)})`);
    tailFileToStderr(this.lastRunLog, 25);
  }
  text(name: string, text: string): void {
    this.check(this.output.includes(text), name, `${name} (no "${text}" in the output)`);
  }
  noText(name: string, text: string): void {
    this.check(!this.output.includes(text), name, `${name} (found "${text}")`);
  }
  log(name: string, text: string, file: string): void {
    this.check(
      readOr(join(this.fakeDir, file)).includes(text),
      name,
      `${name} (no "${text}" in ${file})`,
    );
  }
  noLog(name: string, text: string, file: string): void {
    this.check(
      !readOr(join(this.fakeDir, file)).includes(text),
      name,
      `${name} (found "${text}" in ${file})`,
    );
  }
  count(name: string, pattern: string, file: string, want: number): void {
    const path = join(this.fakeDir, file);
    const regex = new RegExp(pattern);
    const n = existsSync(path) ? lines(readOr(path)).filter((line) => regex.test(line)).length : 0;
    this.check(
      n === want,
      name,
      `${name} (${String(n)} lines match "${pattern}" in ${file}, expected ${String(want)})`,
    );
  }
  file(name: string, path: string, want: string): void {
    if (catText(path) === want) this.ok(name);
    else this.bad(`${name} (got: ${catText(path)})`);
  }
  /** Ends the script with its last line: exit 1 when a check failed. */
  finish(script: string): never {
    if (this.failures !== 0) {
      err(`${script}: ${String(this.failures)} check(s) failed`);
      exit(1);
    }
    out(`${script}: all checks passed`);
    exit(0);
  }
}
