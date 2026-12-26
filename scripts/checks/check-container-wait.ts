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
import { join } from "node:path";

import { findAnsible, setupFakeDocker } from "../lib/ansible.ts";
import { lines, makeWork, readOr, ROOT } from "../lib/check.ts";
import {
  CALLS_LOG,
  createFakePlays,
  emptyFolders,
  extraVars,
  setAnswers,
  writeFakePlay,
} from "../lib/fake-play.ts";

type WaitCase = readonly [
  name: string,
  field: string,
  answers: string,
  want: 0 | "fail",
  text: string,
  calls: string,
  extra: string,
];

const TASKS = join(ROOT, "infrastructure/ansible/tasks/wait-container.yml");
const { playbook } = await findAnsible("check-container-wait");

const work = makeWork();
const fakeDir = setupFakeDocker(work);
const { checks: c, run } = createFakePlays(work, fakeDir);

writeFakePlay(
  join(work, "test.yml"),
  "wait-container.yml",
  `
    - name: The wait under test
      ansible.builtin.import_tasks: ${TASKS}

    - name: Result
      ansible.builtin.debug:
        msg: "RESULT state={{ wait_results[wait_container].state }} ok={{ wait_results[wait_container].ok }}"
`,
);

// name, field (health or status), answers of docker separated by spaces, expected result of the play, text that the
// output must contain, expected number of docker calls, extra variables as JSON
async function checkWait(test: WaitCase): Promise<void> {
  const [name, field, answers, want, text, calls, extra] = test;
  emptyFolders(fakeDir);
  setAnswers(fakeDir, `seq.${field}.memocards-test`, answers);
  const vars = { wait_container: "memocards-test", wait_field: field, wait_delay: 0 };
  await run([...playbook, "test.yml", "-e", extra, ...extraVars(vars)]);
  c.rcIs(`${name}: the play ${want === 0 ? "succeeds" : "fails"}`, want);
  c.text(`${name}: the state is reported`, text);
  const got = lines(readOr(join(fakeDir, CALLS_LOG)));
  c.check(
    String(got.length) === calls && got.every((line) => line === `inspect ${field} memocards-test`),
    `${name}: docker is asked ${calls} time(s)`,
    `${name}: want ${calls} calls, got ${got.join(", ")}`,
  );
}

const cases: readonly WaitCase[] = [
  ["healthy at once", "health", "healthy", 0, "state=healthy ok=True", "1", '{"wait_retries": 5}'],
  [
    "starting, starting, healthy",
    "health",
    "starting starting healthy",
    0,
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
    0,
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
    0,
    "state=unavailable ok=False",
    "3",
    '{"wait_retries": 2, "wait_required": false}',
  ],
  [
    "status running at once",
    "status",
    "running",
    0,
    "state=running ok=True",
    "1",
    '{"wait_ok_states": ["running"], "wait_retries": 4}',
  ],
  [
    "status restarting to the end, recorded",
    "status",
    "restarting",
    0,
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
    0,
    "state=running ok=True",
    "2",
    '{"wait_ok_states": ["healthy", "running"], "wait_retries": 4}',
  ],
];
for (const test of cases) await checkWait(test);

c.finish("check-container-wait");
