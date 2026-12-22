// Checks which local images deploy.yml and the app role remove after a deploy.
//
// docker images prints the newest image first. The playbook used to drop all but the last three entries of that list,
// so the three oldest images stayed and the previous release went first. The choice is now the variable images_to_remove
// in inventory/group_vars/all.yml: the lines are sorted by creation time, the newest image_keep_count ids stay, an id with
// several tags counts once, and the image that ran before the deploy stays (the rescue block starts it again).
// The role app used to trim by tag lines with a shell pipeline of its own and now shares the tasks (tasks/trim-images.yml).
// This script evaluates the variable with ansible-core on localhost for sample outputs of docker images, then runs the
// shared tasks against a fake docker. No host is contacted and docker is not needed.
//
// Usage: npm run check:image-trim
// Needs: ansible (found on PATH, or run through uvx or pipx).
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { basename, join } from "node:path";

import { findAnsible, setupAnsible, setupFakeDocker } from "../lib/ansible.ts";
import {
  capture,
  err,
  errRaw,
  exit,
  lines,
  makeWork,
  out,
  readOr,
  ROOT,
  runToFile,
  tailFileToStderr,
} from "../lib/check.ts";

const GROUP_VARS = join(ROOT, "infrastructure/ansible/inventory/group_vars/all.yml");
const DEPLOY = join(ROOT, "infrastructure/ansible/playbooks/deploy.yml");
const ROLE = join(ROOT, "infrastructure/ansible/roles/app/tasks/main.yml");
const SHARED = join(ROOT, "infrastructure/ansible/tasks/trim-images.yml");
const LABEL_WIDTH = 58;
const ITERATION_LINES = 8;
const IMAGE_ID_WIDTH = 12;
const DEFAULT_KEEP_COUNT = 3;
const SAMPLE_DAY_NEWEST = 5;
const SAMPLE_DAY_PREVIOUS = 4;
const SAMPLE_DAY_THIRD = 3;
const SAMPLE_DAY_SECOND = 2;
const SAMPLE_DAY_OLDEST = 1;
const CALLS_LOG = "calls.log";
const IMAGE_LETTERS = ["a", "b", "c", "d", "e"] as const;
const OLDEST_TWO_JSON = '["dddddddddddd","eeeeeeeeeeee"]';
const OLDEST_TWO_RMI = "dddddddddddd eeeeeeeeeeee";

const { ansible, playbook } = await findAnsible("check-image-trim");
const work = makeWork();
setupAnsible(work);

const state = { failures: 0 };
const pass = (text: string): void => {
  out(`ok    ${text}`);
};
function fail(text: string): void {
  out(`FAIL  ${text}`);
  state.failures++;
}

interface TrimCase {
  name: string;
  imageLines: string[];
  prev: string;
  want: string;
  extra?: string;
}

function trimArgs(query: TrimCase): string[] {
  const vars = JSON.stringify({
    docker_images_list: { stdout_lines: query.imageLines },
    current_image_id: { stdout: query.prev },
  });
  const extra = query.extra ?? "";
  return [
    ...ansible,
    "localhost",
    "-i",
    "localhost,",
    "-c",
    "local",
    "-m",
    "ansible.builtin.debug",
    "-a",
    "var=images_to_remove",
    "-e",
    `@${GROUP_VARS}`,
    "-e",
    vars,
    ...(extra ? ["-e", extra] : []),
    "-e",
    "ansible_python_interpreter=auto_silent",
  ];
}

// sed '1s/^[^{]*//' | jq -c '.images_to_remove'
function parseTrimOutput(stdout: string): string | undefined {
  try {
    const parsed: unknown = JSON.parse(stdout.replace(/^[^{\n]*/, ""));
    const value =
      parsed !== null && typeof parsed === "object"
        ? (parsed as Record<string, unknown>).images_to_remove
        : undefined;
    return JSON.stringify(value ?? null);
  } catch {
    return undefined;
  }
}

// name, docker images lines, id of the image that ran before ("" when none), expected JSON list, optional extra variable
// as key=value (it reaches Ansible as a string, like --extra-vars on the command line)
async function checkTrim(query: TrimCase): Promise<void> {
  const result = await capture(trimArgs(query), {
    cwd: work,
    stderr: join(work, "ansible.err"),
  });
  const actual = parseTrimOutput(result.stdout);
  if (result.rc !== 0 || actual === undefined) {
    err("check-image-trim: ansible could not evaluate images_to_remove:");
    errRaw(readOr(join(work, "ansible.err")));
    exit(1);
  }
  const label = query.name.padEnd(LABEL_WIDTH);
  if (actual === query.want) pass(`${label} ${actual}`);
  else fail(`${label} expected ${query.want}, got ${actual}`);
}

// Five images, newest first as docker prints them: 0.5 is the newest, 0.1 the oldest.
const image = (day: number, id: string, tag: string): string =>
  `2026-12-0${String(day)} 10:00:00 +0000 UTC|${id.repeat(IMAGE_ID_WIDTH)}|${tag}`;
const NEWEST_FIRST = [
  image(SAMPLE_DAY_NEWEST, "a", "0.5"),
  image(SAMPLE_DAY_PREVIOUS, "b", "0.4"),
  image(SAMPLE_DAY_THIRD, "c", "0.3"),
  image(SAMPLE_DAY_SECOND, "d", "0.2"),
  image(SAMPLE_DAY_OLDEST, "e", "0.1"),
];
// The same lines in another order: the result must not depend on the order of docker's output.
const SHUFFLED = [
  image(SAMPLE_DAY_SECOND, "d", "0.2"),
  image(SAMPLE_DAY_NEWEST, "a", "0.5"),
  image(SAMPLE_DAY_OLDEST, "e", "0.1"),
  image(SAMPLE_DAY_THIRD, "c", "0.3"),
  image(SAMPLE_DAY_PREVIOUS, "b", "0.4"),
];
const PREV_D = "sha256:dddddddddddd0000000000000000000000000000000000000000000000000000";
const PREV_B = "sha256:bbbbbbbbbbbb0000000000000000000000000000000000000000000000000000";

await checkTrim({
  name: "five images: the two oldest go",
  imageLines: NEWEST_FIRST,
  prev: "",
  want: OLDEST_TWO_JSON,
});
await checkTrim({
  name: "same lines in another order",
  imageLines: SHUFFLED,
  prev: "",
  want: OLDEST_TWO_JSON,
});
await checkTrim({
  name: "the image that ran before the deploy stays",
  imageLines: NEWEST_FIRST,
  prev: PREV_D,
  want: '["eeeeeeeeeeee"]',
});
await checkTrim({
  name: "the previous image is already one of the newest",
  imageLines: NEWEST_FIRST,
  prev: PREV_B,
  want: OLDEST_TWO_JSON,
});
await checkTrim({
  name: "three images: nothing goes",
  imageLines: NEWEST_FIRST.slice(0, DEFAULT_KEEP_COUNT),
  prev: "",
  want: "[]",
});
await checkTrim({ name: "no images: nothing goes", imageLines: [], prev: "", want: "[]" });
// One id with two tags counts once: four ids, so one goes.
await checkTrim({
  name: "two tags of one id count once",
  imageLines: [
    image(SAMPLE_DAY_NEWEST, "a", "latest"),
    image(SAMPLE_DAY_NEWEST, "a", "0.5"),
    image(SAMPLE_DAY_PREVIOUS, "b", "0.4"),
    image(SAMPLE_DAY_THIRD, "c", "0.3"),
    image(SAMPLE_DAY_SECOND, "d", "0.2"),
  ],
  prev: "",
  want: '["dddddddddddd"]',
});

// image_keep_count given on the command line is a string: the slice must still work.
await checkTrim({
  name: "image_keep_count=2 from --extra-vars (a string)",
  imageLines: NEWEST_FIRST,
  prev: "",
  want: '["cccccccccccc","dddddddddddd","eeeeeeeeeeee"]',
  extra: "image_keep_count=2",
});
// A value that is not a number counts as 3. Zero and negative numbers keep one image: the newest.
await checkTrim({
  name: "image_keep_count=abc counts as 3",
  imageLines: NEWEST_FIRST,
  prev: "",
  want: OLDEST_TWO_JSON,
  extra: "image_keep_count=abc",
});
const ALL_BUT_NEWEST = '["bbbbbbbbbbbb","cccccccccccc","dddddddddddd","eeeeeeeeeeee"]';
await checkTrim({
  name: "image_keep_count=0 still keeps the newest",
  imageLines: NEWEST_FIRST,
  prev: "",
  want: ALL_BUT_NEWEST,
  extra: "image_keep_count=0",
});
await checkTrim({
  name: "image_keep_count=-5 still keeps the newest",
  imageLines: NEWEST_FIRST,
  prev: "",
  want: ALL_BUT_NEWEST,
  extra: "image_keep_count=-5",
});

// The variable is only half of the choice. The tasks that list the images and remove them are shared by deploy.yml and
// roles/app (tasks/trim-images.yml). They are run here against a fake docker (see lib/fake-docker.ts): what is listed,
// in UTC, and which images are removed. The playbook gives the previous image as current_image_id. The role gives it as
// app_current_image_id and maps it to current_image_id when it imports the file, or gives nothing when the capture task
// did not run (ansible-playbook --tags cleanup alone would still capture it, see the text checks below).
const fakeDir = setupFakeDocker(work);

for (const style of ["playbook", "role"]) {
  const extraVars =
    style === "role"
      ? `
      vars:
        current_image_id: "{{ app_current_image_id | default({}) }}"`
      : "";
  writeFileSync(
    join(work, `run-${style}.yml`),
    `---
- name: trim-images.yml against a fake docker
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

    - name: The shared tasks
      ansible.builtin.import_tasks: ${SHARED}${extraVars}
`,
  );
}

interface RunCase {
  name: string;
  style: string;
  prev: string;
  want: string;
  result: string;
  rmiRc: string;
}

interface RunOutcome {
  test: RunCase;
  rc: number;
  runOut: string;
  calls: string[];
  got: string;
}

function writeRunState(style: string, prev: string, rmiRc: string): string {
  rmSync(fakeDir, { recursive: true, force: true });
  mkdirSync(fakeDir, { recursive: true });
  // The oldest first: the order of docker's output must not matter.
  writeFileSync(join(fakeDir, "images"), [...NEWEST_FIRST].reverse().join("\n") + "\n");
  for (const id of IMAGE_LETTERS) {
    writeFileSync(join(fakeDir, `rmi.rc.${id.repeat(IMAGE_ID_WIDTH)}`), `${rmiRc}\n`);
  }
  const key = style === "role" ? "app_current_image_id" : "current_image_id";
  return prev === "-" ? "{}" : JSON.stringify({ [key]: { stdout: prev } });
}

function rmiImages(calls: readonly string[]): string {
  return (
    calls
      .filter((line) => line.startsWith("rmi "))
      .map((line) => line.split(" ")[1])
      .join(" ") || "-"
  );
}

function hasUtcImagesCall(calls: readonly string[]): boolean {
  return calls.some((line) => line.startsWith("images TZ=UTC "));
}

function reportRun(outcome: RunOutcome): void {
  const label = outcome.test.name.padEnd(LABEL_WIDTH);
  if ((outcome.test.result === "0") !== (outcome.rc === 0)) {
    fail(`${label} play rc ${String(outcome.rc)}, wanted ${outcome.test.result}`);
    tailFileToStderr(outcome.runOut, ITERATION_LINES);
    return;
  }
  if (outcome.got !== outcome.test.want) {
    fail(`${label} docker rmi for [${outcome.got}], expected [${outcome.test.want}]`);
    return;
  }
  if (!hasUtcImagesCall(outcome.calls)) {
    fail(`${label} docker images was not run with TZ=UTC`);
    return;
  }
  pass(`${label} docker rmi for [${outcome.got}]`);
}

// name, style (playbook or role), id of the image that ran before ("" none, "-" not captured at all), ids that must be
// removed, in order ("-" none), result of the play (0 or fail), exit code of docker rmi
async function checkRun(test: RunCase): Promise<void> {
  const prevJson = writeRunState(test.style, test.prev, test.rmiRc);
  const runOut = join(work, "run.out");
  const rc = await runToFile(
    [...playbook, `run-${test.style}.yml`, "-e", `@${GROUP_VARS}`, "-e", prevJson],
    runOut,
    { cwd: work, env: { ...process.env, PATH: `${work}/bin:${String(process.env.PATH)}` } },
  );
  const calls = lines(readOr(join(fakeDir, CALLS_LOG)));
  const got = rmiImages(calls);
  reportRun({ test, rc, runOut, calls, got });
}

await checkRun({
  name: "playbook: the two oldest go",
  style: "playbook",
  prev: "",
  want: OLDEST_TWO_RMI,
  result: "0",
  rmiRc: "0",
});
await checkRun({
  name: "playbook: the image that ran before stays",
  style: "playbook",
  prev: PREV_D,
  want: "eeeeeeeeeeee",
  result: "0",
  rmiRc: "0",
});
await checkRun({
  name: "role: the two oldest go (nothing captured)",
  style: "role",
  prev: "-",
  want: OLDEST_TWO_RMI,
  result: "0",
  rmiRc: "0",
});
await checkRun({
  name: "role: the image that ran before stays",
  style: "role",
  prev: PREV_D,
  want: "eeeeeeeeeeee",
  result: "0",
  rmiRc: "0",
});
await checkRun({
  name: "role: no container ran before (empty capture)",
  style: "role",
  prev: "",
  want: OLDEST_TWO_RMI,
  result: "0",
  rmiRc: "0",
});
await checkRun({
  name: "docker rmi rc 1 (image in use) is not an error",
  style: "playbook",
  prev: "",
  want: OLDEST_TWO_RMI,
  result: "0",
  rmiRc: "1",
});
await checkRun({
  name: "docker rmi rc 2 fails the play (all ids tried)",
  style: "playbook",
  prev: "",
  want: OLDEST_TWO_RMI,
  result: "fail",
  rmiRc: "2",
});

// Text checks on the wiring.
function fileHas(name: string, file: string, text: string): void {
  if (readOr(file).includes(text)) pass(`${name.padEnd(LABEL_WIDTH)} ${text}`);
  else fail(`${name.padEnd(LABEL_WIDTH)} missing in ${basename(file)}: ${text}`);
}
function fileLacks(name: string, file: string, text: string): void {
  if (readOr(file).includes(text))
    fail(`${name.padEnd(LABEL_WIDTH)} found in ${basename(file)}: ${text}`);
  else pass(`${name.padEnd(LABEL_WIDTH)} not in ${basename(file)}`);
}
interface BeforeCase {
  name: string;
  file: string;
  first: string;
  later: string;
}

// name, file, text that must come first, text that must come later
function before(check: BeforeCase): void {
  const lineOf = (text: string): string => {
    const index = lines(readOr(check.file)).findIndex((line) => line.includes(text));
    return index < 0 ? "" : String(index + 1);
  };
  const a = lineOf(check.first);
  const b = lineOf(check.later);
  if (a !== "" && b !== "" && Number(a) < Number(b))
    pass(`${check.name.padEnd(LABEL_WIDTH)} line ${a} before line ${b}`);
  else
    fail(
      `${check.name.padEnd(LABEL_WIDTH)} "${check.first}" (line ${a || "none"}) is not before "${check.later}" (line ${b || "none"})`,
    );
}
fileHas("shared tasks list created|id|tag", SHARED, "{{.CreatedAt}}|{{.ID}}|{{.Tag}}");
fileHas("shared tasks list the images in UTC", SHARED, "TZ: UTC");
fileHas("shared tasks remove the images of the variable", SHARED, 'loop: "{{ images_to_remove }}"');
fileHas("deploy.yml imports the shared tasks", DEPLOY, "import_tasks: ../tasks/trim-images.yml");
fileHas("roles/app imports the shared tasks", ROLE, "import_tasks: ../../../tasks/trim-images.yml");
fileHas(
  "roles/app passes the image that ran before",
  ROLE,
  'current_image_id: "{{ app_current_image_id | default({}) }}"',
);
fileLacks("roles/app has no pipeline that trims by tag lines", ROLE, "xargs -r docker rmi");
before({
  name: "deploy.yml reads the running image before compose",
  file: DEPLOY,
  first: "register: current_image_id",
  later: "- name: Deploy application services",
});
before({
  name: "roles/app reads the running image before compose",
  file: ROLE,
  first: "register: app_current_image_id",
  later: "- name: Deploy application services",
});

if (state.failures !== 0) {
  err(`check-image-trim: ${String(state.failures)} check(s) failed`);
  exit(1);
}
out("check-image-trim: all checks passed");
exit(0);
