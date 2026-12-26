// Runs the waits and the summary of roles/monitoring and the whole playbooks/diagnostics.yml with ansible-core on
// localhost against a fake docker, and checks what they report.
//
// Both files ran command tasks with shell syntax ("$(...)", "||", "|", "2>&1"). ansible.builtin.command starts no shell,
// so docker received the syntax as arguments, and failed_when: false hid the failures: the waits of the monitoring role
// never saw a state and the diagnostics showed no logs, no environment and "No" for a listening port. This script runs
// the real tasks, so it fails when a task hands shell syntax to a program. docker, df, netstat and ss are fakes (see
// lib/fake-docker.ts): the fake docker takes exactly the arguments the tasks should send. No host, no real docker.
//
// Usage: npm run check:monitoring-diagnostics
// Needs: ansible-core (found on PATH, or run through uvx or pipx).
import { cpSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { join } from "node:path";

import { copyAnsibleForCheck, findAnsible, setupFakeDocker } from "../lib/ansible.ts";
import { freePorts, makeWork, out } from "../lib/check.ts";
import {
  CALLS_LOG,
  createCopiedPlays,
  emptyFolders,
  extraVars,
  setState,
} from "../lib/fake-play.ts";

const SCRIPT = "check-monitoring-diagnostics";
const HTTP_OK = 200;
const HTTP_NOT_FOUND = 404;
const DIAGNOSTICS = "diagnostics.yml";
const PLAY_SUCCEEDS = "the play succeeds";
const { playbook } = await findAnsible(SCRIPT);
const work = makeWork();

// A copy of what the plays need and a local inventory. The example values arrive as extra vars, as they do from
// node scripts/deploy/ansible-playbook.ts with the real age file.
const { ans, source } = copyAnsibleForCheck(work);
cpSync(join(source, "roles/monitoring"), join(ans, "roles/monitoring"), { recursive: true });
writeFileSync(
  join(ans, "playbooks/monitoring-flow.yml"),
  `---
- name: The monitoring role, as setup.yml runs it
  hosts: vps
  become: false
  gather_facts: false
  roles:
    - monitoring
`,
);
const fakeDir = setupFakeDocker(work, { ANSIBLE_ROLES_PATH: join(ans, "roles") });

const DEPLOY = join(work, "opt/memocards");
// The application port, a port where a local server answers for the monitoring services, and one where nothing listens.
const [PORT, portUp, portDown] = await freePorts();
const monitoringPaths = new Set(["/-/healthy", "/ready", "/api/health"]);
const CPU_SERIES_QUERY =
  'container_cpu_usage_seconds_total{job="cadvisor",container_label_com_docker_compose_service!=""}';
// The Compose services that the local Prometheus has CPU series for.
const seriesServices: string[] = [];
function prometheusAnswer(): string {
  const result = seriesServices.map((service) => ({
    metric: { container_label_com_docker_compose_service: service },
    value: [0, "1"],
  }));
  return JSON.stringify({ status: "success", data: { resultType: "vector", result } });
}
createServer((request, response) => {
  const url = new URL(request.url ?? "/", "http://127.0.0.1");
  if (url.pathname === "/api/v1/query" && url.searchParams.get("query") === CPU_SERIES_QUERY) {
    response.writeHead(HTTP_OK, { "Content-Type": "application/json" }).end(prometheusAnswer());
    return;
  }
  response.writeHead(monitoringPaths.has(url.pathname) ? HTTP_OK : HTTP_NOT_FOUND).end();
}).listen(portUp, "127.0.0.1");
const monitoringPorts = (port: number) =>
  extraVars({ prometheus_port: port, loki_port: port, grafana_port: port });
const plays = await createCopiedPlays({
  script: SCRIPT,
  playbook,
  work,
  fakeDir,
  ans,
  deploy: DEPLOY,
  port: PORT,
});
const c = plays.checks;
const play = (name: string, ...options: string[]) =>
  plays.play(name, ...extraVars({ ansible_host: "localhost", domain: "example.test" }), ...options);
const fresh = () => {
  emptyFolders(DEPLOY, fakeDir);
};
const state = (name: string, text: string) => {
  setState(fakeDir, name, text);
};

// The waits of the role and the summary. The role runs with the tags of its verification part: the route check is skipped
// (it asks a Traefik on port 8080), and so are the config and deploy tasks.
const monitoring = () =>
  play("monitoring-flow.yml", "--tags", "monitoring", "--skip-tags", "config,deploy,routes");

out("--- monitoring 1: all three containers are up");
fresh();
state("seq.health.memocards-docker-socket-proxy", "healthy");
state("seq.health.memocards-grafana-prod", "healthy");
state("seq.status.memocards-traefik", "running");
await monitoring();
c.rcIs(PLAY_SUCCEEDS, 0);
c.log(
  "the socket proxy is asked by its healthcheck state",
  "inspect health memocards-docker-socket-proxy",
  CALLS_LOG,
);
c.log(
  "Grafana is asked by its healthcheck state",
  "inspect health memocards-grafana-prod",
  CALLS_LOG,
);
c.log(
  "Traefik has no healthcheck, it is asked by its status",
  "inspect status memocards-traefik",
  CALLS_LOG,
);
c.text("the summary shows the Traefik state", "Traefik: running");
c.text("the summary shows the socket proxy state", "Docker Socket Proxy: healthy (security layer)");
c.text("the summary shows the Grafana state", "Grafana: localhost:3000 (healthy)");

out("--- monitoring 2: the containers are not in the expected state");
fresh();
state("seq.health.memocards-docker-socket-proxy", "unhealthy");
state("seq.health.memocards-grafana-prod", "starting");
state("seq.status.memocards-traefik", "restarting");
await monitoring();
c.rcIs("the play still succeeds (the waits only inform)", 0);
c.count({
  name: "the socket proxy is asked twice (one retry)",
  pattern: "inspect health memocards-docker-socket-proxy",
  file: CALLS_LOG,
  want: 2,
});
c.count({
  name: "Grafana is asked twice (one retry)",
  pattern: "inspect health memocards-grafana-prod",
  file: CALLS_LOG,
  want: 2,
});
c.count({
  name: "Traefik is asked twice (one retry)",
  pattern: "inspect status memocards-traefik",
  file: CALLS_LOG,
  want: 2,
});
c.text("the summary shows the Traefik state", "Traefik: restarting");
c.text(
  "the summary shows the socket proxy state",
  "Docker Socket Proxy: unhealthy (security layer)",
);
c.text("the summary shows the Grafana state", "Grafana: localhost:3000 (starting)");

out("--- monitoring 3: the containers do not exist");
fresh();
await monitoring();
c.rcIs("the play still succeeds", 0);
c.text("the summary says the Traefik state is unavailable", "Traefik: unavailable");
c.text(
  "the summary says the Grafana state is unavailable",
  "Grafana: localhost:3000 (unavailable)",
);

out("--- monitoring 4: the quick tag skips the waits");
fresh();
await play(
  "monitoring-flow.yml",
  "--tags",
  "monitoring,quick",
  "--skip-tags",
  "config,deploy,routes",
);
c.rcIs(PLAY_SUCCEEDS, 0);
c.count({
  name: "no container is asked",
  pattern: "^inspect ",
  file: CALLS_LOG,
  want: 0,
});
c.text("the summary says nothing was checked", "Traefik: not checked");

// Diagnostics: the whole playbook. The fake docker has no ps and no stats, so those tasks end with an error that the play
// tolerates (failed_when: false), as it does on a host where the container is missing.
out("--- diagnostics 1: the application runs and listens");
fresh();
state("logs.memocards-app-prod", "FAKE-APP-LOG-1\nFAKE-APP-LOG-2");
state(
  "env.memocards-app-prod",
  "SERVER_PORT=8080\nHOME=/root\nDB_HOST=db.test\nPATH=/usr/bin\nAPP_MODE=prod\n" +
    "DB_PASSWORD=probe-secret-123\nDB_PASSWD=probe-passwd-000\nAPP_CREDENTIALS=probe-cred-345\nAPP_API_KEY=probe-key-456\n" +
    "MANAGEMENT_TOKEN=probe-token-789\nJAVA_OPTS=-Dname=APP_NAME",
);
state("listen", `LISTEN 0 4096 *:${String(PORT)} users:(("java",pid=1,fd=9))`);
state("port.memocards-postgres-prod", "");
seriesServices.push("postgres", "app", "app");
await play(DIAGNOSTICS, ...monitoringPorts(portUp));
c.rcIs(PLAY_SUCCEEDS, 0);
c.log(
  "the logs are asked with docker's own arguments",
  "logs --tail 100 memocards-app-prod",
  CALLS_LOG,
);
c.text("the first log line is shown", "FAKE-APP-LOG-1");
c.text("the second log line is shown", "FAKE-APP-LOG-2");
c.text(
  "the environment is filtered and sorted, secrets are masked",
  "APP_API_KEY=******** APP_CREDENTIALS=******** APP_MODE=prod " +
    "DB_HOST=db.test DB_PASSWD=******** DB_PASSWORD=******** MANAGEMENT_TOKEN=******** SERVER_PORT=8080",
);
c.noText("the database password is not shown", "probe-secret-123");
c.noText("an API key is not shown", "probe-key-456");
c.noText("a short password name is not shown", "probe-passwd-000");
c.noText("a credentials variable is not shown", "probe-cred-345");
c.noText("a token is not shown", "probe-token-789");
c.noText("other variables are not shown", "HOME=/root");
c.noText("a variable whose value holds a prefix is not shown", "JAVA_OPTS");
c.text("the listening port is shown", `LISTEN 0 4096 *:${String(PORT)}`);
c.text("the summary says the port is listening", "Port Listening: Yes");
c.log(
  "sh -c gets its script as one argument",
  "exec memocards-app-prod sh -c nc -zv postgres 5432 2>&1 || echo 'Database connection failed' [argc=5]",
  CALLS_LOG,
);
c.text("the database check output is shown", "fake sh -c output");
c.text("a PostgreSQL port that is not published is reported", "Not published on the host");
for (const name of ["Prometheus", "Loki", "Grafana"]) {
  c.text(`${name} is reported healthy`, `${name}: healthy`);
}
c.text("the services with CPU series are shown once each", "CPU series for: app, postgres");

out("--- diagnostics 2: no container, nothing listens");
fresh();
await play(DIAGNOSTICS, ...monitoringPorts(portDown));
c.rcIs("the play fails, Prometheus does not answer", "fail");
c.text("the summary is shown before the failure", "Diagnostic Summary");
c.text("the log fallback is shown", "Could not retrieve logs");
c.text("the environment fallback is shown", "Could not retrieve environment");
c.text("the port fallback is shown", `Port ${String(PORT)} not listening`);
c.text("the summary says the port is not listening", "Port Listening: No");
c.text("a missing PostgreSQL container is reported", "Could not check, is the container running?");
for (const name of ["Prometheus", "Loki", "Grafana"]) {
  c.text(`${name} is reported not healthy`, `${name}: not healthy`);
}

out("--- diagnostics 3: PostgreSQL is published on the host");
fresh();
state("port.memocards-postgres-prod", "5432/tcp -> 0.0.0.0:5432");
await play(DIAGNOSTICS, ...monitoringPorts(portUp));
c.rcIs(PLAY_SUCCEEDS, 0);
c.text("the published port is shown", "Published on the host: 5432/tcp -> 0.0.0.0:5432");

out("--- diagnostics 4: Prometheus answers and has no container CPU series");
fresh();
seriesServices.length = 0;
await play(DIAGNOSTICS, ...monitoringPorts(portUp));
c.rcIs("the play fails", "fail");
c.text("Prometheus itself is reported healthy", "Prometheus: healthy");
c.text("the missing series are reported", "No CPU series with Compose labels (HTTP status 200)");
c.text(
  "the failure names the metric",
  "Prometheus has no container_cpu_usage_seconds_total series",
);

c.finish(SCRIPT);
