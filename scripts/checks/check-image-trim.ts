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
import { basename, join } from "node:path";

import { findAnsible, localModule, setupFakeDocker } from "../lib/ansible.ts";
import { capture, err, errRaw, exit, lines, makeWork, readOr, ROOT } from "../lib/check.ts";
import {
  CALLS_LOG,
  createFakePlays,
  emptyFolders,
  setState,
  writeFakePlay,
} from "../lib/fake-play.ts";
import { FIVE_IMAGES, imageId, imageLine } from "../lib/image-samples.ts";

const SCRIPT = "check-image-trim";
const GROUP_VARS = join(ROOT, "infrastructure/ansible/inventory/group_vars/all.yml");
const DEPLOY = join(ROOT, "infrastructure/ansible/playbooks/deploy.yml");
const ROLE = join(ROOT, "infrastructure/ansible/roles/app/tasks/main.yml");
const SHARED = join(ROOT, "infrastructure/ansible/tasks/trim-images.yml");
const DEFAULT_KEEP_COUNT = 3;
const OLDEST_TWO_JSON = '["dddddddddddd","eeeeeeeeeeee"]';
const OLDEST_TWO_RMI = "dddddddddddd eeeeeeeeeeee";

const { ansible, playbook } = await findAnsible(SCRIPT);
const work = makeWork();
const fakeDir = setupFakeDocker(work);
const { checks: c, run } = createFakePlays(work, fakeDir);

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
  const extra = query.extra === undefined ? [] : [query.extra];
  return localModule(ansible, {
    module: "debug",
    argument: "var=images_to_remove",
    vars: [`@${GROUP_VARS}`, vars, ...extra],
  });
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
  c.check(
    actual === query.want,
    query.name,
    `${query.name}: expected ${query.want}, got ${actual}`,
  );
}

const PREV_D = "sha256:dddddddddddd0000000000000000000000000000000000000000000000000000";
const PREV_B = "sha256:bbbbbbbbbbbb0000000000000000000000000000000000000000000000000000";

await checkTrim({
  name: "five images: the two oldest go",
  imageLines: FIVE_IMAGES,
  prev: "",
  want: OLDEST_TWO_JSON,
});
await checkTrim({
  name: "the previous image is already one of the newest",
  imageLines: FIVE_IMAGES,
  prev: PREV_B,
  want: OLDEST_TWO_JSON,
});
await checkTrim({
  name: "three images: nothing goes",
  imageLines: FIVE_IMAGES.slice(0, DEFAULT_KEEP_COUNT),
  prev: "",
  want: "[]",
});
await checkTrim({ name: "no images: nothing goes", imageLines: [], prev: "", want: "[]" });
// One id with two tags counts once: four ids, so one goes.
await checkTrim({
  name: "two tags of one id count once",
  imageLines: [
    imageLine("a", "latest"),
    imageLine("a", "0.5"),
    imageLine("b", "0.4"),
    imageLine("c", "0.3"),
    imageLine("d", "0.2"),
  ],
  prev: "",
  want: '["dddddddddddd"]',
});

// image_keep_count given on the command line is a string: the slice must still work.
await checkTrim({
  name: "image_keep_count=2 from --extra-vars (a string)",
  imageLines: FIVE_IMAGES,
  prev: "",
  want: '["cccccccccccc","dddddddddddd","eeeeeeeeeeee"]',
  extra: "image_keep_count=2",
});
// A value that is not a number counts as 3. Zero and negative numbers keep one image: the newest.
await checkTrim({
  name: "image_keep_count=abc counts as 3",
  imageLines: FIVE_IMAGES,
  prev: "",
  want: OLDEST_TWO_JSON,
  extra: "image_keep_count=abc",
});
const ALL_BUT_NEWEST = '["bbbbbbbbbbbb","cccccccccccc","dddddddddddd","eeeeeeeeeeee"]';
await checkTrim({
  name: "image_keep_count=0 still keeps the newest",
  imageLines: FIVE_IMAGES,
  prev: "",
  want: ALL_BUT_NEWEST,
  extra: "image_keep_count=0",
});
await checkTrim({
  name: "image_keep_count=-5 still keeps the newest",
  imageLines: FIVE_IMAGES,
  prev: "",
  want: ALL_BUT_NEWEST,
  extra: "image_keep_count=-5",
});

// The variable is only half of the choice. The tasks that list the images and remove them are shared by deploy.yml and
// roles/app (tasks/trim-images.yml). They are run here against a fake docker (see lib/fake-docker.ts): what is listed,
// in UTC, and which images are removed. The playbook gives the previous image as current_image_id. The role gives it as
// app_current_image_id and maps it to current_image_id when it imports the file, or gives nothing when the capture task
// did not run (ansible-playbook --tags cleanup alone would still capture it, see the text checks below).
for (const style of ["playbook", "role"]) {
  const vars =
    style === "role"
      ? `
      vars:
        current_image_id: "{{ app_current_image_id | default({}) }}"`
      : "";
  writeFakePlay(
    join(work, `run-${style}.yml`),
    "trim-images.yml",
    `
    - name: The shared tasks
      ansible.builtin.import_tasks: ${SHARED}${vars}
`,
  );
}

interface RunCase {
  name: string;
  style: string;
  prev: string;
  want: string;
  result?: 0 | "fail";
  rmiRc?: string;
}

function writeRunState(style: string, prev: string, rmiRc: string): string {
  emptyFolders(fakeDir);
  // The oldest first: the order of docker's output must not matter.
  setState(fakeDir, "images", FIVE_IMAGES.toReversed().join("\n"));
  for (const letter of "abcde") setState(fakeDir, `rmi.rc.${imageId(letter)}`, rmiRc);
  const key = style === "role" ? "app_current_image_id" : "current_image_id";
  return prev === "-" ? "{}" : JSON.stringify({ [key]: { stdout: prev } });
}

// name, style (playbook or role), id of the image that ran before ("" none, "-" not captured at all), ids that must be
// removed, in order, result of the play (it succeeds by default), exit code of docker rmi (0 by default)
async function checkRun(test: RunCase): Promise<void> {
  const prevJson = writeRunState(test.style, test.prev, test.rmiRc ?? "0");
  await run([...playbook, `run-${test.style}.yml`, "-e", `@${GROUP_VARS}`, "-e", prevJson]);
  c.rcIs(`${test.name}: result of the play`, test.result ?? 0);
  const calls = lines(readOr(join(fakeDir, CALLS_LOG)));
  const removed = calls
    .filter((line) => line.startsWith("rmi "))
    .map((line) => line.replace("rmi ", ""));
  c.check(
    removed.join(" ") === test.want,
    test.name,
    `${test.name}: docker rmi for [${removed.join(" ")}], expected [${test.want}]`,
  );
  c.check(
    calls.some((line) => line.startsWith("images TZ=UTC ")),
    `${test.name}: the images are listed in UTC`,
  );
}

await checkRun({
  name: "playbook: the two oldest go",
  style: "playbook",
  prev: "",
  want: OLDEST_TWO_RMI,
});
await checkRun({
  name: "playbook: the image that ran before stays",
  style: "playbook",
  prev: PREV_D,
  want: "eeeeeeeeeeee",
});
await checkRun({
  name: "role: the two oldest go (nothing captured)",
  style: "role",
  prev: "-",
  want: OLDEST_TWO_RMI,
});
await checkRun({
  name: "role: the image that ran before stays",
  style: "role",
  prev: PREV_D,
  want: "eeeeeeeeeeee",
});
await checkRun({
  name: "role: no container ran before (empty capture)",
  style: "role",
  prev: "",
  want: OLDEST_TWO_RMI,
});
await checkRun({
  name: "docker rmi rc 1 (image in use) is not an error",
  style: "playbook",
  prev: "",
  want: OLDEST_TWO_RMI,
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
  c.check(readOr(file).includes(text), name, `${name}: missing in ${basename(file)}: ${text}`);
}
interface BeforeCase {
  name: string;
  file: string;
  first: string;
  later: string;
}

// name, file, text that must come first, text that must come later
function before(check: BeforeCase): void {
  const text = readOr(check.file);
  const first = text.indexOf(check.first);
  const later = text.indexOf(check.later);
  c.check(
    first >= 0 && first < later,
    check.name,
    `${check.name}: "${check.first}" is not before "${check.later}"`,
  );
}
fileHas("shared tasks list created|id|tag", SHARED, "{{.CreatedAt}}|{{.ID}}|{{.Tag}}");
fileHas("deploy.yml imports the shared tasks", DEPLOY, "import_tasks: ../tasks/trim-images.yml");
fileHas("roles/app imports the shared tasks", ROLE, "import_tasks: ../../../tasks/trim-images.yml");
fileHas(
  "roles/app passes the image that ran before",
  ROLE,
  'current_image_id: "{{ app_current_image_id | default({}) }}"',
);
c.check(
  !readOr(ROLE).includes("xargs -r docker rmi"),
  "roles/app has no pipeline that trims by tag lines",
);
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

c.finish(SCRIPT);
