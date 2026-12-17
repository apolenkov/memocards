// The ok/FAIL lines of the check scripts that run plays against the fake docker: monitoring, rollback and deploy flow.
// Texts are fixed strings (grep -F); expectCount takes a regular expression, as grep -c does.
import { existsSync } from "node:fs";
import { join } from "node:path";

import { catText, err, exit, lines, out, readOr, tailFileToStderr } from "./lib-check.ts";

const TAIL_LINES = 25;

interface CheckState {
  fakeDir: string;
  lastRunLog: string;
  failures: number;
  output: string;
  rc: number;
}

interface CountQuery {
  name: string;
  pattern: string;
  file: string;
  want: number;
}

interface OutcomeChecks {
  ok(name: string): void;
  bad(name: string): void;
  check(passed: boolean, name: string, failure?: string): void;
  rcIs(name: string, want: 0 | "fail"): void;
  finish(script: string): never;
}

interface ContentChecks {
  text(name: string, text: string): void;
  noText(name: string, text: string): void;
  log(name: string, text: string, file: string): void;
  noLog(name: string, text: string, file: string): void;
  count(query: CountQuery): void;
  file(name: string, path: string, want: string): void;
}

export interface Checks extends OutcomeChecks, ContentChecks {
  readonly fakeDir: string;
  readonly lastRunLog: string;
  /** The output of the last play, on one line. */
  output: string;
  /** The exit status of the last play. */
  rc: number;
}

function finishMethod(state: Readonly<CheckState>): (script: string) => never {
  return (script): never => {
    if (state.failures !== 0) {
      err(`${script}: ${String(state.failures)} check(s) failed`);
      exit(1);
    }
    out(`${script}: all checks passed`);
    exit(0);
  };
}

function outcomeMethods(state: Readonly<CheckState>, recordFailure: () => void): OutcomeChecks {
  const ok = (name: string): void => {
    out(`ok    ${name}`);
  };
  const bad = (name: string): void => {
    out(`FAIL  ${name}`);
    recordFailure();
  };
  return {
    ok,
    bad,
    check: (passed, name, failure = name) => {
      if (passed) ok(name);
      else bad(failure);
    },
    rcIs: (name, want) => {
      if ((want === 0) === (state.rc === 0)) {
        ok(name);
        return;
      }
      bad(`${name} (play rc ${String(state.rc)}, wanted ${String(want)})`);
      tailFileToStderr(state.lastRunLog, TAIL_LINES);
    },
    finish: finishMethod(state),
  };
}

function reportMethod(
  recordFailure: () => void,
): (passed: boolean, name: string, failure: string) => void {
  return (passed, name, failure): void => {
    if (passed) out(`ok    ${name}`);
    else {
      out(`FAIL  ${failure}`);
      recordFailure();
    }
  };
}

function textMethods(
  state: Readonly<CheckState>,
  report: (passed: boolean, name: string, failure: string) => void,
): Pick<ContentChecks, "text" | "noText"> {
  return {
    text: (name, text) => {
      report(state.output.includes(text), name, `${name} (no "${text}" in the output)`);
    },
    noText: (name, text) => {
      report(!state.output.includes(text), name, `${name} (found "${text}")`);
    },
  };
}

function logMethods(
  state: Readonly<CheckState>,
  report: (passed: boolean, name: string, failure: string) => void,
): Pick<ContentChecks, "log" | "noLog"> {
  return {
    log: (name, text, file) => {
      report(
        readOr(join(state.fakeDir, file)).includes(text),
        name,
        `${name} (no "${text}" in ${file})`,
      );
    },
    noLog: (name, text, file) => {
      report(
        !readOr(join(state.fakeDir, file)).includes(text),
        name,
        `${name} (found "${text}" in ${file})`,
      );
    },
  };
}

function countMethod(
  state: Readonly<CheckState>,
  report: (passed: boolean, name: string, failure: string) => void,
): (query: CountQuery) => void {
  return (query): void => {
    const path = join(state.fakeDir, query.file);
    const regex = new RegExp(query.pattern);
    const n = existsSync(path) ? lines(readOr(path)).filter((line) => regex.test(line)).length : 0;
    report(
      n === query.want,
      query.name,
      `${query.name} (${String(n)} lines match "${query.pattern}" in ${query.file}, expected ${String(query.want)})`,
    );
  };
}

function fileMethod(recordFailure: () => void): (name: string, path: string, want: string) => void {
  return (name, path, want): void => {
    if (catText(path) === want) out(`ok    ${name}`);
    else {
      out(`FAIL  ${name} (got: ${catText(path)})`);
      recordFailure();
    }
  };
}

export function createChecks(fakeDir: string, lastRunLog = ""): Checks {
  const state: CheckState = { fakeDir, lastRunLog, failures: 0, output: "", rc: 0 };
  const recordFailure = (): void => {
    state.failures++;
  };
  const report = reportMethod(recordFailure);
  return {
    get output() {
      return state.output;
    },
    set output(value: string) {
      state.output = value;
    },
    get rc() {
      return state.rc;
    },
    set rc(value: number) {
      state.rc = value;
    },
    fakeDir,
    lastRunLog,
    ...outcomeMethods(state, recordFailure),
    ...textMethods(state, report),
    ...logMethods(state, report),
    count: countMethod(state, report),
    file: fileMethod(recordFailure),
  };
}
