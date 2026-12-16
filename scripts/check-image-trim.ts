// Checks which local images deploy.yml and the app role remove after a deploy.
//
// docker images prints the newest image first. The playbook used to drop all but the last three entries of that list,
// so the three oldest images stayed and the previous release went first. The choice is now the variable images_to_remove
// in inventory/group_vars/all.yml: the lines are sorted by creation time, the newest image_keep_count ids stay, an id with
// several tags counts once, and the image that ran before the deploy stays (the rescue block starts it again).
// The role app used to trim by tag lines with a shell pipeline of its own and now shares the tasks (tasks/trim_images.yml).
// This script evaluates the variable with ansible-core on localhost for sample outputs of docker images, then runs the
// shared tasks against a fake docker. No host is contacted and docker is not needed.
//
// Usage: scripts/check-image-trim.sh
// Needs: ansible (found on PATH, or run through uvx or pipx).
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { basename, join } from "node:path";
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
} from "./lib-check.ts";
import { findAnsible, setupAnsible, setupFakeDocker } from "./lib-ansible.ts";

const GROUP_VARS = join(ROOT, "infrastructure/ansible/inventory/group_vars/all.yml");
const DEPLOY = join(ROOT, "infrastructure/ansible/playbooks/deploy.yml");
const ROLE = join(ROOT, "infrastructure/ansible/roles/app/tasks/main.yml");
const SHARED = join(ROOT, "infrastructure/ansible/tasks/trim_images.yml");

const { ansible, playbook } = await findAnsible("check-image-trim");
const work = makeWork();
setupAnsible(work);

let failures = 0;
const pass = (text: string) => {
  out(`ok    ${text}`);
};
function fail(text: string): void {
  out(`FAIL  ${text}`);
  failures++;
}

// name, docker images lines, id of the image that ran before ("" when none), expected JSON list, optional extra variable
// as key=value (it reaches Ansible as a string, like --extra-vars on the command line)
async function checkTrim(
  name: string,
  imageLines: string[],
  prev: string,
  want: string,
  extra = "",
): Promise<void> {
  const vars = JSON.stringify({
    docker_images_list: { stdout_lines: imageLines },
    current_image_id: { stdout: prev },
  });
  const result = await capture(
    [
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
    ],
    { cwd: work, stderr: join(work, "ansible.err") },
  );
  // sed '1s/^[^{]*//' | jq -c '.images_to_remove'
  let actual: string | undefined;
  try {
    const parsed: unknown = JSON.parse(result.stdout.replace(/^[^{\n]*/, ""));
    const value =
      parsed !== null && typeof parsed === "object"
        ? (parsed as Record<string, unknown>).images_to_remove
        : undefined;
    actual = JSON.stringify(value ?? null);
  } catch {
    actual = undefined;
  }
  if (result.rc !== 0 || actual === undefined) {
    err("check-image-trim: ansible could not evaluate images_to_remove:");
    errRaw(readOr(join(work, "ansible.err")));
    exit(1);
  }
  const label = name.padEnd(58);
  if (actual === want) pass(`${label} ${actual}`);
  else fail(`${label} expected ${want}, got ${actual}`);
}

// Five images, newest first as docker prints them: 0.5 is the newest, 0.1 the oldest.
const image = (day: number, id: string, tag: string) =>
  `2026-12-0${String(day)} 10:00:00 +0000 UTC|${id.repeat(12)}|${tag}`;
const NEWEST_FIRST = [
  image(5, "a", "0.5"),
  image(4, "b", "0.4"),
  image(3, "c", "0.3"),
  image(2, "d", "0.2"),
  image(1, "e", "0.1"),
];
// The same lines in another order: the result must not depend on the order of docker's output.
const SHUFFLED = [
  image(2, "d", "0.2"),
  image(5, "a", "0.5"),
  image(1, "e", "0.1"),
  image(3, "c", "0.3"),
  image(4, "b", "0.4"),
];
const PREV_D = "sha256:dddddddddddd0000000000000000000000000000000000000000000000000000";
const PREV_B = "sha256:bbbbbbbbbbbb0000000000000000000000000000000000000000000000000000";

await checkTrim(
  "five images: the two oldest go",
  NEWEST_FIRST,
  "",
  '["dddddddddddd","eeeeeeeeeeee"]',
);
await checkTrim("same lines in another order", SHUFFLED, "", '["dddddddddddd","eeeeeeeeeeee"]');
await checkTrim(
  "the image that ran before the deploy stays",
  NEWEST_FIRST,
  PREV_D,
  '["eeeeeeeeeeee"]',
);
await checkTrim(
  "the previous image is already one of the newest",
  NEWEST_FIRST,
  PREV_B,
  '["dddddddddddd","eeeeeeeeeeee"]',
);
await checkTrim("three images: nothing goes", NEWEST_FIRST.slice(0, 3), "", "[]");
await checkTrim("no images: nothing goes", [], "", "[]");
// One id with two tags counts once: four ids, so one goes.
await checkTrim(
  "two tags of one id count once",
  [
    image(5, "a", "latest"),
    image(5, "a", "0.5"),
    image(4, "b", "0.4"),
    image(3, "c", "0.3"),
    image(2, "d", "0.2"),
  ],
  "",
  '["dddddddddddd"]',
);

// image_keep_count given on the command line is a string: the slice must still work.
await checkTrim(
  "image_keep_count=2 from --extra-vars (a string)",
  NEWEST_FIRST,
  "",
  '["cccccccccccc","dddddddddddd","eeeeeeeeeeee"]',
  "image_keep_count=2",
);
// A value that is not a number counts as 3. Zero and negative numbers keep one image: the newest.
await checkTrim(
  "image_keep_count=abc counts as 3",
  NEWEST_FIRST,
  "",
  '["dddddddddddd","eeeeeeeeeeee"]',
  "image_keep_count=abc",
);
const ALL_BUT_NEWEST = '["bbbbbbbbbbbb","cccccccccccc","dddddddddddd","eeeeeeeeeeee"]';
await checkTrim(
  "image_keep_count=0 still keeps the newest",
  NEWEST_FIRST,
  "",
  ALL_BUT_NEWEST,
  "image_keep_count=0",
);
await checkTrim(
  "image_keep_count=-5 still keeps the newest",
  NEWEST_FIRST,
  "",
  ALL_BUT_NEWEST,
  "image_keep_count=-5",
);

// The variable is only half of the choice. The tasks that list the images and remove them are shared by deploy.yml and
// roles/app (tasks/trim_images.yml). They are run here against a fake docker (see fake-docker.ts): what is listed,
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
- name: trim_images.yml against a fake docker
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

// name, style (playbook or role), id of the image that ran before ("" none, "-" not captured at all), ids that must be
// removed, in order ("-" none), result of the play (0 or fail), exit code of docker rmi
async function checkRun(
  name: string,
  style: string,
  prev: string,
  want: string,
  result: string,
  rmiRc: string,
): Promise<void> {
  rmSync(fakeDir, { recursive: true, force: true });
  mkdirSync(fakeDir, { recursive: true });
  // The oldest first: the order of docker's output must not matter.
  writeFileSync(join(fakeDir, "images"), [...NEWEST_FIRST].reverse().join("\n") + "\n");
  for (const id of ["a", "b", "c", "d", "e"])
    writeFileSync(join(fakeDir, `rmi.rc.${id.repeat(12)}`), `${rmiRc}\n`);
  const key = style === "role" ? "app_current_image_id" : "current_image_id";
  const prevJson = prev === "-" ? "{}" : JSON.stringify({ [key]: { stdout: prev } });
  const runOut = join(work, "run.out");
  const rc = await runToFile(
    [...playbook, `run-${style}.yml`, "-e", `@${GROUP_VARS}`, "-e", prevJson],
    runOut,
    { cwd: work, env: { ...process.env, PATH: `${work}/bin:${String(process.env.PATH)}` } },
  );
  const calls = lines(readOr(join(fakeDir, "calls.log")));
  const got =
    calls
      .filter((line) => line.startsWith("rmi "))
      .map((line) => line.split(" ")[1])
      .join(" ") || "-";
  const label = name.padEnd(58);
  if ((result === "0") !== (rc === 0)) {
    fail(`${label} play rc ${String(rc)}, wanted ${result}`);
    tailFileToStderr(runOut, 8);
  } else if (got !== want) {
    fail(`${label} docker rmi for [${got}], expected [${want}]`);
  } else if (!calls.some((line) => line.startsWith("images TZ=UTC "))) {
    fail(`${label} docker images was not run with TZ=UTC`);
  } else {
    pass(`${label} docker rmi for [${got}]`);
  }
}

await checkRun(
  "playbook: the two oldest go",
  "playbook",
  "",
  "dddddddddddd eeeeeeeeeeee",
  "0",
  "0",
);
await checkRun(
  "playbook: the image that ran before stays",
  "playbook",
  PREV_D,
  "eeeeeeeeeeee",
  "0",
  "0",
);
await checkRun(
  "role: the two oldest go (nothing captured)",
  "role",
  "-",
  "dddddddddddd eeeeeeeeeeee",
  "0",
  "0",
);
await checkRun("role: the image that ran before stays", "role", PREV_D, "eeeeeeeeeeee", "0", "0");
await checkRun(
  "role: no container ran before (empty capture)",
  "role",
  "",
  "dddddddddddd eeeeeeeeeeee",
  "0",
  "0",
);
await checkRun(
  "docker rmi rc 1 (image in use) is not an error",
  "playbook",
  "",
  "dddddddddddd eeeeeeeeeeee",
  "0",
  "1",
);
await checkRun(
  "docker rmi rc 2 fails the play (all ids tried)",
  "playbook",
  "",
  "dddddddddddd eeeeeeeeeeee",
  "fail",
  "2",
);

// Text checks on the wiring.
function fileHas(name: string, file: string, text: string): void {
  if (readOr(file).includes(text)) pass(`${name.padEnd(58)} ${text}`);
  else fail(`${name.padEnd(58)} missing in ${basename(file)}: ${text}`);
}
function fileLacks(name: string, file: string, text: string): void {
  if (readOr(file).includes(text)) fail(`${name.padEnd(58)} found in ${basename(file)}: ${text}`);
  else pass(`${name.padEnd(58)} not in ${basename(file)}`);
}
// name, file, text that must come first, text that must come later
function before(name: string, file: string, first: string, later: string): void {
  const lineOf = (text: string) => {
    const index = lines(readOr(file)).findIndex((line) => line.includes(text));
    return index < 0 ? "" : String(index + 1);
  };
  const a = lineOf(first);
  const b = lineOf(later);
  if (a !== "" && b !== "" && Number(a) < Number(b))
    pass(`${name.padEnd(58)} line ${a} before line ${b}`);
  else
    fail(
      `${name.padEnd(58)} "${first}" (line ${a || "none"}) is not before "${later}" (line ${b || "none"})`,
    );
}
fileHas("shared tasks list created|id|tag", SHARED, "{{.CreatedAt}}|{{.ID}}|{{.Tag}}");
fileHas("shared tasks list the images in UTC", SHARED, "TZ: UTC");
fileHas("shared tasks remove the images of the variable", SHARED, 'loop: "{{ images_to_remove }}"');
fileHas("deploy.yml imports the shared tasks", DEPLOY, "import_tasks: ../tasks/trim_images.yml");
fileHas("roles/app imports the shared tasks", ROLE, "import_tasks: ../../../tasks/trim_images.yml");
fileHas(
  "roles/app passes the image that ran before",
  ROLE,
  'current_image_id: "{{ app_current_image_id | default({}) }}"',
);
fileLacks("roles/app has no pipeline that trims by tag lines", ROLE, "xargs -r docker rmi");
before(
  "deploy.yml reads the running image before compose",
  DEPLOY,
  "register: current_image_id",
  "- name: Deploy application services",
);
before(
  "roles/app reads the running image before compose",
  ROLE,
  "register: app_current_image_id",
  "- name: Deploy application services",
);

if (failures !== 0) {
  err(`check-image-trim: ${String(failures)} check(s) failed`);
  exit(1);
}
out("check-image-trim: all checks passed");
exit(0);
