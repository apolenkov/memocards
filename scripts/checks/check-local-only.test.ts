// The supported repository workflow is local-only; use fake commands and read-only source checks.
import assert from "node:assert/strict";
import { copyFileSync, existsSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { capture, makeWork, ROOT, runMerged } from "../lib/check.ts";

const EXECUTABLE = 0o755;

function source(path: string): string {
  return readFileSync(join(ROOT, path), "utf8");
}

await test("production rollout sources are absent and local launch sources remain", () => {
  for (const path of [
    "docker-compose.prod.yml",
    "docker-compose.infrastructure.yml",
    "infrastructure/ansible/playbooks/deploy.yml",
    "scripts/deploy/ansible-playbook.ts",
    "openspec/specs/deployment/spec.md",
  ]) {
    assert.equal(existsSync(join(ROOT, path)), false, path);
  }
  for (const path of ["docker-compose.yml", "docker-compose.dev.yml", "scripts/demo.ts"]) {
    assert.ok(existsSync(join(ROOT, path)), path);
  }
});

await test("the local image target builds without publishing an image", async () => {
  const work = makeWork();
  copyFileSync(join(ROOT, "Makefile"), join(work, "Makefile"));
  writeFileSync(join(work, "gradlew"), "#!/bin/sh\nprintf '%s\\n' \"$*\" > gradle-calls\n", {
    mode: EXECUTABLE,
  });
  writeFileSync(join(work, "docker"), '#!/bin/sh\n[ "$1" = images ] || exit 64\n', {
    mode: EXECUTABLE,
  });
  const result = await runMerged(["make", "jib"], {
    cwd: work,
    env: { PATH: `${work}:/usr/bin:/bin` },
  });
  assert.equal(result.rc, 0, result.out);
  assert.equal(readFileSync(join(work, "gradle-calls"), "utf8").trim(), "jibDockerBuild");
  assert.doesNotMatch(source("Makefile"), /^jib-push:/mu);
  assert.match(source("build.gradle.kts"), /Remote image publication is not supported/u);
});

await test("Compose supports only the local development profile without a production router", () => {
  const base = source("docker-compose.yml");
  assert.doesNotMatch(base, /^\s*- prod$|traefik\./mu);
  assert.match(base, /^\s*postgres:/mu);
  assert.match(base, /^\s*app:/mu);
  const override = source("docker-compose.dev.yml");
  assert.match(override, /127\.0\.0\.1:8080:8080/u);
  assert.match(override, /127\.0\.0\.1:\$\{POSTGRES_PORT:-5432\}:5432/u);
});

await test("manual CI checks local Compose and security without publishing or deploying", () => {
  const pr = source(".github/workflows/pr.yml");
  assert.match(pr, /workflow_dispatch:/u);
  assert.match(pr, /Validate docker-compose\.yml/u);
  assert.match(pr, /Validate docker-compose\.dev\.yml/u);
  assert.doesNotMatch(
    pr,
    /docker-compose\.(?:prod|infrastructure)\.yml|check:image-tag|ansible-playbook/u,
  );
  const security = source(".github/workflows/security.yml");
  assert.match(security, /dependency-scan:/u);
  assert.doesNotMatch(security, /docker pull|docker login|packages: read/u);
});

await test("former local deployment credentials remain ignored without accessing them", async () => {
  const paths = [
    "infrastructure/ansible/secrets.yml",
    "infrastructure/ansible/secrets.yml.bak",
    "infrastructure/ansible/secrets.yml.age",
    "infrastructure/ansible/inventory/hosts.yml",
    "infrastructure/ansible/inventory/hosts.yml.bak",
    "infrastructure/ansible/inventory/hosts.yml.age",
    "infrastructure/ansible/.vault_pass",
  ];
  const result = await capture(["git", "check-ignore", "--no-index", ...paths], { cwd: ROOT });
  assert.equal(result.rc, 0);
  assert.deepEqual(result.stdout.trim().split("\n").toSorted(), paths.toSorted());
});

await test("all former nested ignore rules retain their scope", async () => {
  const localFiles = ["probe.log", "probe.tmp", ".DS_Store"];
  const deploymentFiles = [
    "probe.retry",
    ".vault_pass",
    ".vault_password",
    "secrets.yml",
    "secrets.yml.age",
    "secrets.yml.decrypted",
    "secrets.yml.bak",
    ".ansible/probe",
    "__pycache__/probe",
    "probe.pyc",
    "probe.pyo",
    ".idea/probe",
    ".vscode/probe",
    "probe.swp",
    "probe.swo",
    "probe~",
  ];
  const paths = [
    ...["infrastructure", "infrastructure/nested"].flatMap((prefix) =>
      localFiles.map((file) => `${prefix}/${file}`),
    ),
    ...["infrastructure/ansible", "infrastructure/ansible/nested"].flatMap((prefix) =>
      [...localFiles, ...deploymentFiles].map((file) => `${prefix}/${file}`),
    ),
    "infrastructure/ansible/inventory/hosts.yml.bak",
    "infrastructure/ansible/tmp/probe",
  ];
  const ignored = await capture(["git", "check-ignore", "--no-index", ...paths], { cwd: ROOT });
  assert.equal(ignored.rc, 0);
  assert.deepEqual(ignored.stdout.trim().split("\n").toSorted(), paths.toSorted());
  const outside = [
    "outside/probe.log",
    "outside/probe.tmp",
    "infrastructure/other/probe.retry",
    "infrastructure/other/secrets.yml.bak",
    "infrastructure/ansible/nested/inventory/hosts.yml.bak",
    "infrastructure/ansible/nested/tmp/probe",
  ];
  const visible = await capture(["git", "check-ignore", "--no-index", ...outside], { cwd: ROOT });
  assert.equal(visible.rc, 1);
  assert.equal(visible.stdout, "");
});

await test("the local package check retains native quality and test gates without rollout scripts", () => {
  const manifest = source("package.json");
  assert.doesNotMatch(
    manifest,
    /"check:(?:deploy-flow|ansible-age|rollback|image-tag|jib-push|image-trim|monitoring-diagnostics|container-wait|command-shell-syntax)"/u,
  );
  assert.match(manifest, /"demo": "node scripts\/demo\.ts"/u);
  assert.match(manifest, /"docker:cleanup:local": "node scripts\/trim-local-images\.ts"/u);
  assert.match(manifest, /"check": "[^"]+npm run lint:yaml && npm test"/u);
});

await test("the local app never pulls a remote fallback image but PostgreSQL can resolve its image", () => {
  const base = source("docker-compose.yml");
  const postgres = base.slice(base.indexOf("  postgres:"), base.indexOf("  app:"));
  const app = base.slice(base.indexOf("  app:"), base.indexOf("\nvolumes:"));
  assert.match(app, /^ {4}pull_policy: never$/mu);
  assert.doesNotMatch(postgres, /pull_policy: never/u);
});

await test("Trivy scans the current local build archive with the existing security policy", () => {
  const workflow = source(".github/workflows/security.yml");
  assert.match(workflow, /jibDockerBuild/u);
  assert.match(workflow, /docker image inspect memocards:security-scan/u);
  assert.match(
    workflow,
    /docker save --output "\$RUNNER_TEMP\/memocards-local\.tar" memocards:security-scan/u,
  );
  assert.match(workflow, /test -s "\$RUNNER_TEMP\/memocards-local\.tar"/u);
  assert.match(workflow, /input: \$\{\{ runner\.temp \}\}\/memocards-local\.tar/u);
  assert.doesNotMatch(workflow, /image-ref:|docker pull|docker login|packages: read/u);
  assert.match(workflow, /severity: "CRITICAL,HIGH"/u);
  assert.ok(workflow.includes('.[0].version == "2.1.0"'));
  assert.ok(workflow.includes('.tool.driver.name == "Trivy" and (.results | type == "array")'));
  assert.ok(workflow.includes('select(.level == "error")'));
  assert.match(workflow, /if \[ "\$FINDINGS" -gt 0 \]; then/u);
  assert.match(workflow, /Upload Trivy results to GitHub Security tab/u);
  assert.match(workflow, /Upload Trivy report artifact/u);
});
