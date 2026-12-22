// Checks that the image tag reaches docker compose.
//
// The production image is chosen in three places: the Ansible variables (app_image, app_version),
// the template roles/app/templates/env.prod.j2 that writes APP_IMAGE, and the image line of docker-compose.yml.
// A tag lost in any one of them makes a pinned deploy and a rollback by tag start latest without any error.
// This script renders the real template with Ansible on localhost (no host is contacted, no secret is read),
// lets docker compose resolve the real compose files with the rendered file as the server does, and compares
// the image of the app service with the expected one.
//
// Usage: scripts/check-image-tag.sh
// Needs: docker compose and ansible (found on PATH, or run through uvx or pipx).
import { copyFileSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

import { findAnsible, setupAnsible } from "./lib-ansible.ts";
import {
  capture,
  commandExists,
  err,
  errRaw,
  exit,
  lines,
  makeWork,
  out,
  readOr,
  ROOT,
  runToFile,
} from "./lib-check.ts";

// A variable exported in the shell outranks the environment file and would make the compose checks fail.
delete process.env.APP_IMAGE;
delete process.env.APP_VERSION;

const ANSIBLE_DIR = join(ROOT, "infrastructure/ansible");
const REPO = "ghcr.io/apolenkov/memocards";
const DIGEST = "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
const COMPOSE_FILE = "docker-compose.yml";
const COMPOSE_INFRASTRUCTURE_FILE = "docker-compose.infrastructure.yml";
const COMPOSE_PROD_FILE = "docker-compose.prod.yml";
const NAME_WIDTH = 52;
const state = { failures: 0 };

if (!commandExists("docker")) {
  err("check-image-tag: docker is required");
  exit(2);
}
const { ansible } = await findAnsible("check-image-tag");

const work = makeWork();
const app = join(work, "app");
setupAnsible(work);

// The compose files are copied next to the rendered environment file, the layout of /opt/memocards on the server.
mkdirSync(app);
for (const name of [COMPOSE_FILE, COMPOSE_INFRASTRUCTURE_FILE, COMPOSE_PROD_FILE]) {
  copyFileSync(join(ROOT, name), join(app, name));
}

function report(name: string, expected: string, actual: string): void {
  if (expected === actual) {
    out(`ok    ${name.padEnd(NAME_WIDTH)} ${actual}`);
  } else {
    out(`FAIL  ${name.padEnd(NAME_WIDTH)} expected ${expected}, got ${actual}`);
    state.failures++;
  }
}

function renderArgs(extra: string): string[] {
  const dummies =
    '{"secret_demo_admin_password":"x","secret_demo_user_password":"x","secret_test_user_password":"x"}';
  return [
    ...ansible,
    "localhost",
    "-i",
    "localhost,",
    "-c",
    "local",
    "-m",
    "ansible.builtin.template",
    "-a",
    `src=${ANSIBLE_DIR}/roles/app/templates/env.prod.j2 dest=${app}/.env mode=0600`,
    "-e",
    `@${ANSIBLE_DIR}/inventory/group_vars/all.yml`,
    "-e",
    dummies,
    "-e",
    extra,
    "-e",
    "ansible_python_interpreter=auto_silent",
  ];
}

// Renders env.prod.j2 with the real group_vars; extra is a JSON object of extra variables (--extra-vars outrank group_vars).
async function renderEnv(extra: string): Promise<void> {
  const log = join(work, "ansible.log");
  const rc = await runToFile(renderArgs(extra), log, { cwd: work });
  if (rc !== 0) {
    err("check-image-tag: ansible could not render the template:");
    errRaw(readOr(log));
    exit(1);
  }
}

/** docker compose ... config --format json | jq -r '.services.app.image' */
async function composeImage(args: string[], env: NodeJS.ProcessEnv = process.env): Promise<string> {
  const result = await capture(["docker", "compose", ...args, "config", "--format", "json"], {
    cwd: app,
    env,
  });
  let config: unknown;
  try {
    config = JSON.parse(result.stdout);
  } catch {
    return "";
  }
  const image = (config as { services?: { app?: { image?: unknown } } } | null)?.services?.app
    ?.image;
  return imageText(image);
}

function imageText(image: unknown): string {
  if (image === undefined || image === null) return "null";
  if (typeof image === "string") return image;
  if (typeof image === "number" || typeof image === "boolean") return String(image);
  return JSON.stringify(image);
}

// Image of the app service as docker compose resolves it for production, the way deploy.yml starts it.
const prodImage = (env?: NodeJS.ProcessEnv) =>
  composeImage(
    [
      "-p",
      "memocards-prod",
      "-f",
      COMPOSE_FILE,
      "-f",
      COMPOSE_INFRASTRUCTURE_FILE,
      "-f",
      COMPOSE_PROD_FILE,
      "--profile",
      "prod",
    ],
    env,
  );

// Ansible variables to the image that docker compose runs.
async function checkDeploy(name: string, extra: string, expected: string): Promise<void> {
  await renderEnv(extra);
  report(`deploy: ${name}`, expected, await prodImage());
}

await checkDeploy("defaults", "{}", `${REPO}:latest`);
await checkDeploy("app_version=0.1", '{"app_version":"0.1"}', `${REPO}:0.1`);
await checkDeploy("app_version is empty", '{"app_version":""}', `${REPO}:latest`);
await checkDeploy("app_image with a tag", `{"app_image":"${REPO}:0.2"}`, `${REPO}:0.2`);
await checkDeploy(
  "tag in app_image wins over app_version",
  `{"app_image":"${REPO}:0.2","app_version":"0.1"}`,
  `${REPO}:0.2`,
);
await checkDeploy(
  "app_image with a digest",
  `{"app_image":"${REPO}@${DIGEST}"}`,
  `${REPO}@${DIGEST}`,
);
await checkDeploy(
  "registry with a port, app_version=0.3",
  '{"app_image":"localhost:5000/memocards","app_version":"0.3"}',
  "localhost:5000/memocards:0.3",
);

// A release tag carries dots and hyphens. It must arrive whole on every path: a reference that is split on
// either character, or on the colon of a registry port, starts a different image.
const TAGS = ["v1.2.3-rc.1", "sha-abc1234"];
for (const tag of TAGS) {
  await checkDeploy(`app_version=${tag}`, `{"app_version":"${tag}"}`, `${REPO}:${tag}`);
  await checkDeploy(`app_image tag ${tag}`, `{"app_image":"${REPO}:${tag}"}`, `${REPO}:${tag}`);
  await checkDeploy(
    `registry with a port, ${tag}`,
    `{"app_image":"localhost:5000/memocards","app_version":"${tag}"}`,
    `localhost:5000/memocards:${tag}`,
  );
  await checkDeploy(
    `registry with a port in app_image, ${tag}`,
    `{"app_image":"localhost:5000/memocards:${tag}"}`,
    `localhost:5000/memocards:${tag}`,
  );
}

// The rollback (tasks/rollback.yml, imported by the rescue block of deploy.yml) starts the previous image with APP_IMAGE set
// to its ID in the process environment, after it put the old .env and docker-compose.yml back. docker compose lets the
// process environment outrank the .env file, so the old image starts even when the .env names only a repository or still
// names the failed release.
await renderEnv('{"app_version":"0.9"}');
report("rescue: .env names the failed release", `${REPO}:0.9`, await prodImage());
report(
  "rescue: APP_IMAGE=<image id> outranks .env",
  DIGEST,
  await prodImage({ ...process.env, APP_IMAGE: DIGEST }),
);

// The image line of docker-compose.yml alone, without the playbooks (local runs read .env.example copied to .env).
const devImage = (envFile: string) =>
  composeImage(["--env-file", envFile, "-f", COMPOSE_FILE, "--profile", "dev"]);
const unset = lines(readFileSync(join(ROOT, ".env.example"), "utf8")).filter(
  (line) => !line.startsWith("APP_IMAGE="),
);
const writeEnv = (name: string, extra: string[]) => {
  writeFileSync(join(app, name), [...unset, ...extra].map((line) => line + "\n").join(""));
  return join(app, name);
};
writeEnv("unset.env", []);
report(
  "compose: .env.example as shipped",
  `${REPO}:latest`,
  await devImage(join(ROOT, ".env.example")),
);
report(
  "compose: APP_IMAGE unset, APP_VERSION=0.5",
  `${REPO}:0.5`,
  await devImage(writeEnv("version.env", ["APP_VERSION=0.5"])),
);
report(
  "compose: APP_IMAGE is a full reference, wins",
  `${REPO}:0.7`,
  await devImage(writeEnv("full.env", [`APP_IMAGE=${REPO}:0.7`, "APP_VERSION=0.5"])),
);
for (const tag of TAGS) {
  const version = writeEnv("version.env", [`APP_VERSION=${tag}`]);
  const full = writeEnv("full.env", [`APP_IMAGE=${REPO}:${tag}`]);
  report(`compose: APP_VERSION=${tag}`, `${REPO}:${tag}`, await devImage(version));
  report(`compose: APP_IMAGE tag ${tag}`, `${REPO}:${tag}`, await devImage(full));
}

// The playbooks and roles take the image from app_image_ref. A bare app_image there pulls an image without the tag,
// and a task that sets app_image or app_image_ref itself is ignored when --extra-vars give the same name.
// The guard is textual. It does not run the tasks, and it does not see a value set in a vars file of a role or in a
// flow-style mapping, so a change of variable precedence needs a review of its own.
const bare = /\{\{ *app_image *\}\}|^ +app_image(_ref)? *: *[^ {]/;
function grepTree(dir: string): string[] {
  const hits: string[] = [];
  for (const entry of readdirSync(dir, { withFileTypes: true }).sort((a, b) =>
    a.name < b.name ? -1 : 1,
  )) {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) hits.push(...grepTree(path));
    else
      lines(readOr(path)).forEach((line, index) => {
        if (bare.test(line)) hits.push(`${path}:${String(index + 1)}:${line}`);
      });
  }
  return hits;
}
const hits = ["playbooks", "roles", "tasks"].flatMap((dir) => grepTree(join(ANSIBLE_DIR, dir)));
if (hits.length > 0) {
  for (const hit of hits) out(hit);
  out(
    "FAIL  playbooks, roles and tasks must use app_image_ref and must not set app_image or app_image_ref (see the lines above)",
  );
  state.failures++;
} else {
  out(
    `ok    ${"playbooks, roles and tasks use app_image_ref".padEnd(NAME_WIDTH)} no bare app_image, no override`,
  );
}

if (state.failures !== 0) {
  err(`check-image-tag: ${String(state.failures)} check(s) failed`);
  exit(1);
}
out("check-image-tag: all checks passed");
exit(0);
