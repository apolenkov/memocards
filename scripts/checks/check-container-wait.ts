// Checks infrastructure/ansible/tasks/wait-container.yml, the wait that deploy.yml shares.
//
// The waits used to be command tasks with shell syntax ($(...), ||, 2>/dev/null). The command module passes that to
// docker as arguments, so the old waits got rc 2 or rc 1 with an empty or accidental output, and failed_when: false
// hid it. This script runs the real tasks file with ansible-core on localhost against a fake docker (see
// lib/fake-docker.ts) that accepts only the exact arguments of a real call, and checks: the wait ends at the first
// expected state, it retries while the state is not expected (retries + 1 calls in all), it fails when the state never
// is, and it only records the result when wait_required is false.
//
// Usage: npm run check:container-wait
// Needs: ansible-core (found on PATH, or run through uvx or pipx). No docker, no host, no network.
import { existsSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";

import { findAnsible, setupFakeDocker } from "../lib/ansible.ts";
import {
  err,
  exit,
  lines,
  makeWork,
  out,
  readOr,
  ROOT,
  runMerged,
  squeeze,
  tailToStderr,
} from "../lib/check.ts";

type WaitCase = readonly [
  name: string,
  field: string,
  answers: string,
  want: string,
  text: string,
  calls: string,
  extra: string,
];

const TASKS = join(ROOT, "infrastructure/ansible/tasks/wait-container.yml");
const NAME_WIDTH = 52;
const TAIL_LINES = 12;
const { playbook } = await findAnsible("check-container-wait");

const work = makeWork();
const fakeDir = setupFakeDocker(work);

writeFileSync(
  join(work, "test.yml"),
  `---
- name: wait-container.yml against a fake docker
  hosts: localhost
  connection: local
  gather_facts: false
  tasks:
    # Safety: the real docker must never be reached from here.
    - name: Gate, docker is the fake one
      ansible.builtin.command: docker --version
      register: gate
      changed_when: false
      failed_when: gate.stdout != "FAKE-DOCKER"

    - name: The wait under test
      ansible.builtin.import_tasks: ${TASKS}

    - name: Result
      ansible.builtin.debug:
        msg: "RESULT state={{ wait_results[wait_container].state }} ok={{ wait_results[wait_container].ok }}"
`,
);

const state = { failures: 0 };

function isFakeStateEntry(entry: string): boolean {
  return entry.startsWith("seq.") || entry.startsWith("n.") || entry === "calls.log";
}

function clearFakeState(): void {
  for (const entry of readdirSync(fakeDir)) {
    if (isFakeStateEntry(entry)) rmSync(join(fakeDir, entry), { force: true });
  }
}

function writeAnswers(field: string, answers: string): void {
  writeFileSync(join(fakeDir, `seq.${field}.memocards-test`), answers.replaceAll(" ", "\n") + "\n");
}

function waitArguments(field: string, extra: string): string[] {
  return [
    ...playbook,
    "test.yml",
    "-e",
    extra,
    "-e",
    "wait_container=memocards-test",
    "-e",
    `wait_field=${field}`,
    "-e",
    "wait_delay=0",
  ];
}

function runWait(field: string, extra: string): Promise<{ rc: number; out: string }> {
  return runMerged(waitArguments(field, extra), {
    cwd: work,
    env: { ...process.env, PATH: `${work}/bin:${String(process.env.PATH)}` },
  });
}

// grep -c "^inspect FIELD memocards-test$" calls.log 2>/dev/null || true: empty when there is no log.
function countWaitCalls(field: string): string {
  const log = join(fakeDir, "calls.log");
  if (!existsSync(log)) return "";
  const callsLine = `inspect ${field} memocards-test`;
  return String(lines(readOr(log)).filter((line) => line === callsLine).length);
}

function reportWaitFailure(name: string, line: string, output: string): void {
  out(`FAIL  ${name.padEnd(NAME_WIDTH)} ${line}`);
  tailToStderr(output, TAIL_LINES);
  state.failures++;
}

// name, field (health or status), answers of docker separated by spaces, expected result of the play (0 or fail), text
// that the output must contain, expected number of docker calls, extra variables as JSON
async function checkWait(test: WaitCase): Promise<void> {
  const [name, field, answers, want, text, calls, extra] = test;
  clearFakeState();
  writeAnswers(field, answers);
  const { rc, out: output } = await runWait(field, extra);
  const got = countWaitCalls(field);
  if ((want === "0") !== (rc === 0)) {
    reportWaitFailure(name, `play rc ${String(rc)}, wanted ${want}`, output);
    return;
  }
  if (squeeze(output).includes(text) && got === calls) {
    out(`ok    ${name.padEnd(NAME_WIDTH)} docker calls: ${got}`);
    return;
  }
  reportWaitFailure(name, `want text "${text}" and ${calls} calls, got ${got} calls`, output);
}

const checks: readonly WaitCase[] = [
  [
    "healthy at once",
    "health",
    "healthy",
    "0",
    "state=healthy ok=True",
    "1",
    '{"wait_retries": 5}',
  ],
  [
    "starting, starting, healthy",
    "health",
    "starting starting healthy",
    "0",
    "state=healthy ok=True",
    "3",
    '{"wait_retries": 5}',
  ],
  [
    "unhealthy to the end, required",
    "health",
    "unhealthy",
    "fail",
    "is unhealthy after 3 retries",
    "4",
    '{"wait_retries": 3}',
  ],
  [
    "the hint reaches the failure message",
    "health",
    "unhealthy",
    "fail",
    "HINT-TEXT",
    "2",
    '{"wait_retries": 1, "wait_hint": "HINT-TEXT"}',
  ],
  [
    "unhealthy to the end, only recorded",
    "health",
    "unhealthy",
    "0",
    "state=unhealthy ok=False",
    "4",
    '{"wait_retries": 3, "wait_required": false}',
  ],
  [
    "container missing, required",
    "health",
    "ERROR",
    "fail",
    "is unavailable after 2 retries",
    "3",
    '{"wait_retries": 2}',
  ],
  [
    "container missing, only recorded",
    "health",
    "ERROR",
    "0",
    "state=unavailable ok=False",
    "3",
    '{"wait_retries": 2, "wait_required": false}',
  ],
  [
    "status running at once",
    "status",
    "running",
    "0",
    "state=running ok=True",
    "1",
    '{"wait_ok_states": ["running"], "wait_retries": 4}',
  ],
  [
    "status restarting to the end, recorded",
    "status",
    "restarting",
    "0",
    "state=restarting ok=False",
    "3",
    '{"wait_ok_states": ["running"], "wait_retries": 2, "wait_required": false}',
  ],
  [
    "status restarting to the end, required",
    "status",
    "restarting",
    "fail",
    "is restarting after 2 retries",
    "3",
    '{"wait_ok_states": ["running"], "wait_retries": 2}',
  ],
  [
    "two states accepted",
    "health",
    "starting running",
    "0",
    "state=running ok=True",
    "2",
    '{"wait_ok_states": ["healthy", "running"], "wait_retries": 4}',
  ],
];
for (const test of checks) await checkWait(test);

if (state.failures !== 0) {
  err(`check-container-wait: ${String(state.failures)} check(s) failed`);
  exit(1);
}
out("check-container-wait: all checks passed");
exit(0);
