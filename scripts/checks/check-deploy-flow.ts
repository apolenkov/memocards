// Runs the whole playbooks/deploy.yml with ansible-core on localhost against a fake docker, and checks how its parts fit.
//
// The other check scripts run one tasks file each (the wait, the rollback, the image trim). This one runs the playbook
// itself, so it also covers what the files do not: the imports of the shared tasks, the variables they read, the
// summaries, the backups that the copy tasks make and the rescue block restores. A copy of the ansible directory is
// used, with the example values passed as extra vars and a local inventory, so nothing in the repository changes. docker
// and df are fakes (see lib/fake-docker.ts), community.docker.docker_image_pull is a stub, an HTTP server answers the
// health URL, become is off and app_deploy_path is a temporary folder. No host, no real docker, no ghcr.io.
//
// Usage: npm run check:deploy-flow
// Needs: ansible-core (found on PATH, or run through uvx or pipx) and python3.
import { copyFileSync, cpSync, mkdirSync, readdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

import { copyAnsibleForCheck, findAnsible, setupFakeDocker } from "../lib/ansible.ts";
import {
  catText,
  freePorts,
  jqRaw,
  makeWork,
  out,
  readOr,
  requireCommands,
  ROOT,
} from "../lib/check.ts";
import {
  CALLS_LOG,
  COMPOSE_FILES_LOG,
  createCopiedPlays,
  emptyFolders,
  extraVars,
  serveFiles,
  setAnswers,
  setState,
} from "../lib/fake-play.ts";
import { FIVE_IMAGES } from "../lib/image-samples.ts";

const SCRIPT = "check-deploy-flow";
const COMPOSE_FILE = "docker-compose.yml";
const ENV_FILE = ".env";
const OLD_ENV_CONTENT = "OLD-ENV\n";
const OLD_COMPOSE_CONTENT = "OLD-COMPOSE\n";
const OLD_ENV = "OLD-ENV";
const OLD_COMPOSE = "OLD-COMPOSE";
const COMPOSE_CALL_PATTERN = "^compose ";
const PLAY_SUCCEEDS = "the play succeeds";
const PLAY_FAILS = "the play fails";
const DEPLOYED_SUMMARY = "Application Deployed Successfully";

requireCommands(SCRIPT, "python3");
const { playbook } = await findAnsible(SCRIPT);
const work = makeWork();

// A copy of the playbooks and an inventory. The playbooks no longer read a secrets file; the example values arrive as
// extra vars, as they do from node scripts/deploy/ansible-playbook.ts with the real age file.
const { repo, ans, source } = copyAnsibleForCheck(work);
mkdirSync(join(ans, "roles/app"), { recursive: true });
cpSync(join(source, "roles/app/templates"), join(ans, "roles/app/templates"), { recursive: true });
copyFileSync(join(ROOT, COMPOSE_FILE), join(repo, COMPOSE_FILE));

// The stub of the one collection module the playbook uses.
const coll = join(work, "colls/ansible_collections/community/docker");
mkdirSync(join(coll, "plugins/modules"), { recursive: true });
writeFileSync(
  join(coll, "plugins/modules/docker_image_pull.py"),
  `#!/usr/bin/python
from __future__ import annotations

DOCUMENTATION = r"""
module: docker_image_pull
short_description: stub of the pull, for tests
description: Does nothing.
options:
  name:
    type: str
    required: true
author: test
"""

from ansible.module_utils.basic import AnsibleModule


def main():
    module = AnsibleModule(argument_spec={"name": {"type": "str", "required": True}}, supports_check_mode=True)
    module.exit_json(changed=False, msg="stub pull of " + module.params["name"])


if __name__ == "__main__":
    main()
`,
);

const fakeDir = setupFakeDocker(work, { ANSIBLE_COLLECTIONS_PATH: join(work, "colls") });

// The health URL: a local server answers 200 on one port.
const [port] = await freePorts();
serveFiles(work, port, {
  "actuator/health": '{"status":"UP"}',
  "actuator/info": '{"app":{"version":"test"}}',
});

const PREV_ID = "sha256:dddddddddddd0000000000000000000000000000000000000000000000000000";
const DEPLOY = join(work, "opt/memocards");
const { checks: c, play } = await createCopiedPlays({
  script: SCRIPT,
  playbook,
  work,
  fakeDir,
  ans,
  deploy: DEPLOY,
  port,
});

// A case: pg (answers of the postgres healthcheck), appStatus (answers of the app container status), grafana (answers of
// the Grafana healthcheck), grafanaEnabled (true or false, the playbook default when empty), prev (id of the image that
// ran before, empty for a first deploy), tags (ansible-playbook --tags), check (a dry run with --check).
interface Case {
  pg: string;
  appStatus: string;
  prev: string;
  tags: string;
  grafana: string;
  grafanaEnabled: string;
  appVersion: string;
  check: boolean;
}
const base: Case = {
  pg: "healthy",
  appStatus: "running",
  prev: PREV_ID,
  tags: "",
  grafana: "healthy",
  grafanaEnabled: "",
  appVersion: "",
  check: false,
};
function writeCaseFiles(k: Case): void {
  writeFileSync(join(DEPLOY, ENV_FILE), OLD_ENV_CONTENT);
  writeFileSync(join(DEPLOY, COMPOSE_FILE), OLD_COMPOSE_CONTENT);
  setAnswers(fakeDir, "seq.health.memocards-postgres-prod", k.pg);
  setAnswers(fakeDir, "seq.status.memocards-app-prod", k.appStatus);
  setAnswers(fakeDir, "seq.health.memocards-app-prod", "healthy");
  setAnswers(fakeDir, "seq.health.memocards-grafana-prod", k.grafana);
  setAnswers(fakeDir, "seq.status.memocards-traefik", "running");
  setState(
    fakeDir,
    "seq.full.memocards-app-prod",
    "Status: running, Health: healthy, ExitCode: 0, RestartCount: 0",
  );
  setAnswers(fakeDir, "seq.config.memocards-app-prod", "ghcr.io/apolenkov/memocards:0.4");
  if (k.prev !== "") setAnswers(fakeDir, "seq.image.memocards-app-prod", k.prev);
  setState(fakeDir, "images", FIVE_IMAGES.join("\n"));
}

function deployOptions(k: Case): string[] {
  const args = extraVars({ rollback_http_retries: 1, rollback_http_delay: 0 });
  if (k.grafanaEnabled) args.push("-e", `{"grafana_enabled": ${k.grafanaEnabled}}`);
  if (k.appVersion) args.push(...extraVars({ app_version: k.appVersion }), "-v");
  if (k.tags) args.push("--tags", k.tags);
  if (k.check) args.push("--check");
  return args;
}

async function runCase(change: Partial<Case>): Promise<void> {
  const k = { ...base, ...change };
  emptyFolders(DEPLOY, fakeDir);
  writeCaseFiles(k);
  await play("deploy.yml", ...deployOptions(k));
}

/** find DEPLOY -maxdepth 1 -name PATTERN | wc -l, for a pattern NAME.*~ */
function backups(name: string): number {
  return readdirSync(DEPLOY).filter((entry) => entry.startsWith(name + ".") && entry.endsWith("~"))
    .length;
}
const history = (key: string) =>
  jqRaw(join(DEPLOY, "deployments/latest.json"), ["health_check", key]);

out("--- case 1: a healthy deploy");
await runCase({});
c.rcIs(PLAY_SUCCEEDS, 0);
c.text("the success summary is printed", DEPLOYED_SUMMARY);
c.text("the summary shows the PostgreSQL state", "PostgreSQL: healthy");
c.count({
  name: "docker compose runs once",
  pattern: COMPOSE_CALL_PATTERN,
  file: CALLS_LOG,
  want: 1,
});
c.log("compose reads the new docker-compose.yml", "services:", COMPOSE_FILES_LOG);
c.check(backups(COMPOSE_FILE) === 1, "one backup of docker-compose.yml is kept");
c.check(backups(ENV_FILE) === 1, "one backup of .env is kept");
c.log("the image that ran before is read", "inspect image memocards-app-prod", CALLS_LOG);
c.text("the summary shows Grafana as ready", "Grafana: READY ✅");
c.count({
  name: "Grafana is asked once, by its healthcheck state",
  pattern: "inspect health memocards-grafana-prod",
  file: CALLS_LOG,
  want: 1,
});
c.count({
  name: "only the oldest image is removed (the previous one stays)",
  pattern: "^rmi ",
  file: CALLS_LOG,
  want: 1,
});
c.log("the oldest image is removed", "rmi eeeeeeeeeeee", CALLS_LOG);
c.check(history("postgres") === "healthy", "the deployment history records the PostgreSQL state");
if (history("http_health") === "healthy") c.ok("the deployment history records the HTTP health");
else c.bad(`the deployment history records the HTTP health (${history("http_health")})`);

out("--- case 2: PostgreSQL never gets healthy, an image ran before");
await runCase({ pg: "starting" });
c.rcIs(PLAY_FAILS, "fail");
c.text(
  "the gate names the container and the state",
  "memocards-postgres-prod is starting after 1 retries",
);
c.text("the rollback completes", "Deployment failed and rollback completed.");
c.text(
  "the summary names the restored image",
  `Restored image: ghcr.io/apolenkov/memocards:0.4 (${PREV_ID})`,
);
c.count({
  name: "docker compose runs twice: deploy and rollback",
  pattern: COMPOSE_CALL_PATTERN,
  file: CALLS_LOG,
  want: 2,
});
c.log("the rollback starts the old image by ID", `compose APP_IMAGE=${PREV_ID}`, CALLS_LOG);
c.file(".env is the old one afterwards", join(DEPLOY, ENV_FILE), OLD_ENV);
c.file("docker-compose.yml is the old one afterwards", join(DEPLOY, COMPOSE_FILE), OLD_COMPOSE);
// The files that the second compose call (the rollback) found in the deploy directory.
const composeCalls = readOr(join(fakeDir, COMPOSE_FILES_LOG))
  .split(/^(?=== compose call)/m)
  .filter((part) => part.startsWith("== compose call"));
const lastCompose = composeCalls[1] ?? "";
c.check(
  lastCompose.includes(OLD_ENV) &&
    lastCompose.includes(OLD_COMPOSE) &&
    !lastCompose.includes("services:"),
  "the rollback compose call sees the old .env and the old docker-compose.yml",
);
c.noText("the success summary is not printed", DEPLOYED_SUMMARY);

out("--- case 3: PostgreSQL never gets healthy on a first deploy");
await runCase({ pg: "starting", prev: "" });
c.rcIs(PLAY_FAILS, "fail");
c.text("the rollback is not attempted", "was NOT ATTEMPTED");
c.text("the summary asks for manual work", "MANUAL INTERVENTION REQUIRED!");
c.count({
  name: "docker compose runs once: no rollback",
  pattern: COMPOSE_CALL_PATTERN,
  file: CALLS_LOG,
  want: 1,
});

out("--- case 4: the application container keeps restarting");
await runCase({ appStatus: "restarting" });
c.rcIs(PLAY_FAILS, "fail");
c.text("the wait names the state", "memocards-app-prod is restarting after 1 retries");
c.text("the wait gives the likely causes", "This usually indicates an application startup error");
c.text("the rollback completes", "Deployment failed and rollback completed.");

// A run limited by tags does not enter the deploy block. The tasks tagged always must not need what only the block sets.
out("--- case 5: ansible-playbook --tags config (the block does not run)");
await runCase({ tags: "config" });
c.rcIs(PLAY_SUCCEEDS, 0);
c.text("the summary says the PostgreSQL state was not checked", "PostgreSQL: NOT CHECKED");
c.count({
  name: "docker compose is not started",
  pattern: COMPOSE_CALL_PATTERN,
  file: CALLS_LOG,
  want: 0,
});
c.file(
  "docker-compose.yml is replaced",
  join(DEPLOY, COMPOSE_FILE),
  catText(join(repo, COMPOSE_FILE)),
);

out("--- case 6: ansible-playbook --tags history");
await runCase({ tags: "history" });
c.rcIs(PLAY_SUCCEEDS, 0);
c.check(
  history("postgres") === "unknown",
  "the deployment history says the PostgreSQL state is unknown",
);
if (history("http_health") === "unknown")
  c.ok("the deployment history says the HTTP check did not run");
else c.bad(`the deployment history says the HTTP check did not run (${history("http_health")})`);

// The Grafana check only informs: the play goes on, the summary tells what was seen.
out("--- case 7: Grafana never gets healthy");
await runCase({ grafana: "starting" });
c.rcIs(PLAY_SUCCEEDS, 0);
c.text("the summary shows Grafana as not ready", "Grafana: NOT READY ⚠️");
c.count({
  name: "Grafana is asked twice (one retry)",
  pattern: "inspect health memocards-grafana-prod",
  file: CALLS_LOG,
  want: 2,
});
c.text("the success summary is printed", DEPLOYED_SUMMARY);

out("--- case 8: Grafana is disabled");
await runCase({ grafanaEnabled: "false" });
c.rcIs(PLAY_SUCCEEDS, 0);
c.text("the summary shows Grafana as disabled", "Grafana: DISABLED");
c.count({
  name: "Grafana is not asked",
  pattern: "memocards-grafana-prod",
  file: CALLS_LOG,
  want: 0,
});

// A pinned version, which is also how a rollback by tag is run: the pull and the .env that compose reads carry the tag.
out("--- case 9: --extra-vars app_version");
await runCase({ appVersion: "0.2" });
c.rcIs(PLAY_SUCCEEDS, 0);
c.text("the pinned tag is pulled", "stub pull of ghcr.io/apolenkov/memocards:0.2");
c.noText("latest is not pulled", "stub pull of ghcr.io/apolenkov/memocards:latest");
c.log(
  "compose reads the pinned tag from .env",
  "APP_IMAGE=ghcr.io/apolenkov/memocards:0.2",
  COMPOSE_FILES_LOG,
);

// The documented dry run from infrastructure/ansible/README.md. The preflight probes are read-only and must run in check
// mode (a command is skipped there by default, and the disk parse then fails on an empty stdout_lines); the deploy block
// must not run at all. Nothing on the server may change: no compose call, the same .env and docker-compose.yml.
out("--- case 10: --check (the documented dry run)");
await runCase({ check: true });
c.rcIs("the check run succeeds", 0);
c.text("the preflight passes in check mode", "Pre-Deployment Checks - PASSED");
c.text("the check reads the disk space", "Disk space: 90 GB available");
c.text("Grafana is reported as not checked", "Grafana: NOT CHECKED");
c.text("the check reports that nothing changed", "Check Mode: No Changes Were Made");
c.noText("the deploy summary is not printed", DEPLOYED_SUMMARY);
c.count({
  name: "docker compose is not started",
  pattern: COMPOSE_CALL_PATTERN,
  file: CALLS_LOG,
  want: 0,
});
c.file(".env is not rewritten", join(DEPLOY, ENV_FILE), OLD_ENV);
c.file("docker-compose.yml is not rewritten", join(DEPLOY, COMPOSE_FILE), OLD_COMPOSE);

// The summary is tagged always, so it also runs when the tags skip the preflight that sets its values: a check run
// limited to history must print what was not checked instead of failing on an undefined variable.
out("--- case 11: --check --tags history");
await runCase({ tags: "history", check: true });
c.rcIs("the check run with --tags history succeeds", 0);
c.text("the check summary says the disk space was not checked", "Disk space: NOT CHECKED");
c.noText("the deploy summary is not printed", DEPLOYED_SUMMARY);

c.finish(SCRIPT);
