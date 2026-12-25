// The fake docker, df, netstat and ss of the check scripts. make-fake-docker.ts puts small executables named after them on
// PATH; each runs this file with its own name first: node fake-docker.ts docker ARGS... State lives in $FAKE_DIR.
//
// The fake understands exactly the commands the deploy tasks use and nothing else (any other command exits 125), so a
// task that passes shell syntax to docker as arguments fails here as it fails on a server:
//   docker --version                         prints FAKE-DOCKER, the gate of the test plays
//   docker info                              exits 0
//   docker inspect --format F NAME           F is one of {{.State.Health.Status}}, {{.State.Status}}, {{.Image}},
//                                            {{.Config.Image}} or the long status line of deploy.yml. The answer of call N
//                                            is line N of state/seq.KIND.NAME (the last line repeats), ERROR means rc 1, no
//                                            file means no such container. Words after the first name are answered like
//                                            docker does: rc 1 and an error for each, the first name still prints.
//   docker images ...                        prints state/images
//   docker rmi -f ID                         exits with state/rmi.rc.ID (default 0)
//   docker container prune -f --filter label=com.docker.compose.project=memocards-prod prints a reclaimed-space line
//   docker logs --tail N NAME                prints state/logs.NAME, or an error and rc 1 when there is no such file
//   docker exec NAME env                     prints state/env.NAME, or an error and rc 1 when there is no such file
//   docker exec NAME sh -c SCRIPT            exactly these five arguments: SCRIPT must arrive as one argument. Prints a
//                                            line and logs the number of arguments. Any other exec exits 125.
//   docker port NAME                         prints state/port.NAME, or an error and rc 1 when there is no such file
//   docker compose ...                       logs APP_IMAGE and the .env and docker-compose.yml found in the working
//                                            directory at that moment; exits with state/compose.rc (default 0)
//   df -BG PATH                              prints a table with 90G available
//   netstat                                  is not installed: "command not found", rc 127, as on a minimal server
//   ss -tlnp                                 prints a header and the lines of state/listen (none: only the header)
// Every docker call except --version is logged to state/calls.log. Nothing here reaches a real docker.
import { appendFileSync, existsSync, readFileSync, writeFileSync, writeSync } from "node:fs";

const EXIT_BAD_ARGS = 125;
const EXIT_NOT_FOUND = 127;
const RMI_ARG_COUNT = 3;
const LOGS_ARG_COUNT = 4;
const PORT_ARG_COUNT = 2;
const EXEC_ENV_ARG_COUNT = 3;
const EXEC_SH_ARG_COUNT = 5;

const [tool = "", ...argv] = process.argv.slice(2);
const state = process.env.FAKE_DIR ?? "";

interface DockerRequest {
  args: string[];
  all: string;
}

interface InspectParse {
  code: number | undefined;
  format: string;
  names: string[];
}

interface InspectTokenStep {
  format: string;
  nextIndex: number;
  code: number | undefined;
  name: string | undefined;
}

interface InspectTarget {
  name: string;
  kind: string;
}

function print(fd: number, text: string): void {
  writeSync(fd, text);
}
function read(file: string): string | undefined {
  try {
    return readFileSync(file, "utf8");
  } catch {
    return undefined;
  }
}
function nonEmptyOr(value: string | undefined, fallback: string): string {
  return value === undefined || value === "" ? fallback : value;
}
/** The lines of a file as sed and tail see them. */
function fileLines(text: string): string[] {
  const all = text.split("\n");
  if (all.at(-1) === "") all.pop();
  return all;
}
/** exit "$(cat FILE 2>/dev/null || echo 0)" */
function codeFrom(file: string): number {
  const text = read(file);
  return text === undefined ? 0 : Number.parseInt(text.trim(), 10) || 0;
}
function log(line: string): void {
  appendFileSync(`${state}/calls.log`, line + "\n");
}
function cat(file: string): number {
  const text = read(file);
  if (text === undefined) {
    print(2, `cat: ${file}: No such file or directory\n`);
    return 1;
  }
  print(1, text);
  return 0;
}

function answer(key: string): number {
  const text = read(`${state}/seq.${key}`);
  if (text === undefined) {
    print(2, `Error response from daemon: No such object: ${key}\n`);
    return 1;
  }
  const counter = `${state}/n.${key}`;
  const n = (Number.parseInt(read(counter) ?? "0", 10) || 0) + 1;
  writeFileSync(counter, `${String(n)}\n`);
  const all = fileLines(text);
  let line = all[n - 1] ?? "";
  if (line === "") line = all.at(-1) ?? "";
  if (line === "ERROR") {
    print(2, `Error response from daemon: No such object: ${key}\n`);
    return 1;
  }
  print(1, line + "\n");
  return 0;
}

const formats: Record<string, string> = {
  "{{.State.Health.Status}}": "health",
  "{{.State.Status}}": "status",
  "{{.Image}}": "image",
  "{{.Config.Image}}": "config",
  "Status: {{.State.Status}}, Health: {{.State.Health.Status}}, ExitCode: {{.State.ExitCode}}, RestartCount: {{.RestartCount}}":
    "full",
};

function inspectFormatStep(
  args: readonly string[],
  index: number,
  format: string,
): InspectTokenStep | undefined {
  const arg = args[index];
  if (arg === undefined) return undefined;
  if (arg === "--format") {
    const value = args[index + 1];
    if (value === undefined) {
      return {
        format,
        nextIndex: index + 1,
        code: fail("fake docker: --format needs a value", 1),
        name: undefined,
      };
    }
    return { format: value, nextIndex: index + 2, code: undefined, name: undefined };
  }
  if (arg.startsWith("--format=")) {
    return {
      format: arg.slice("--format=".length),
      nextIndex: index + 1,
      code: undefined,
      name: undefined,
    };
  }
  return undefined;
}

function applyInspectToken(
  args: readonly string[],
  index: number,
  format: string,
): InspectTokenStep {
  const arg = args[index];
  if (arg === undefined) {
    return { format, nextIndex: index + 1, code: undefined, name: undefined };
  }
  if (arg.startsWith("-")) {
    const step = inspectFormatStep(args, index, format);
    if (step !== undefined) return step;
    return {
      format,
      nextIndex: index + 1,
      code: fail(`fake docker: unsupported inspect option: ${arg}`, 1),
      name: undefined,
    };
  }
  return { format, nextIndex: index + 1, code: undefined, name: arg };
}

function parseInspectArgs(args: readonly string[]): InspectParse {
  let format = "";
  const names: string[] = [];
  let index = 0;
  while (index < args.length) {
    const step = applyInspectToken(args, index, format);
    format = step.format;
    if (step.name !== undefined) names.push(step.name);
    if (step.code !== undefined) return { code: step.code, format, names };
    index = step.nextIndex;
  }
  return { code: undefined, format, names };
}

function inspectTarget(parsed: InspectParse): InspectTarget | undefined {
  const name = parsed.names[0];
  if (parsed.format === "" || name === undefined) {
    fail("fake docker: inspect needs --format and a name", 1);
    return undefined;
  }
  const kind = formats[parsed.format];
  if (kind === undefined) {
    fail(`fake docker: unknown inspect format: ${parsed.format}`, 1);
    return undefined;
  }
  return { name, kind };
}

function reportExtraNames(names: readonly string[]): boolean {
  let reported = false;
  for (const extra of names) {
    if (extra !== "") {
      print(2, `Error: No such object: ${extra}\n`);
      reported = true;
    }
  }
  return reported;
}

function inspect(args: string[]): number {
  const parsed = parseInspectArgs(args);
  if (parsed.code !== undefined) return parsed.code;
  const target = inspectTarget(parsed);
  if (target === undefined) return 1;
  log(`inspect ${target.kind} ${target.name}`);
  const rc = answer(`${target.kind}.${target.name}`);
  if (reportExtraNames(parsed.names.slice(1))) return 1;
  return rc;
}

function fail(message: string, code: number): number {
  print(2, message + "\n");
  return code;
}

function compose(all: string): number {
  const image = nonEmptyOr(process.env.APP_IMAGE, "unset");
  log(`compose APP_IMAGE=${image} ${all}`);
  const env = read(".env");
  const file = read("docker-compose.yml");
  appendFileSync(
    `${state}/compose-files.log`,
    `== compose call, APP_IMAGE=${image}\n-- .env\n${env ?? "(missing)\n"}` +
      `-- docker-compose.yml\n${file ?? "(missing)\n"}`,
  );
  return codeFrom(`${state}/compose.rc`);
}

function rmiCommand(request: DockerRequest): number {
  const { args, all } = request;
  if (args.length !== RMI_ARG_COUNT || args[1] !== "-f") {
    return fail(`fake docker: bad rmi arguments: ${all}`, EXIT_BAD_ARGS);
  }
  const id = args[2];
  if (id === undefined) return fail(`fake docker: bad rmi arguments: ${all}`, EXIT_BAD_ARGS);
  log(`rmi ${id}`);
  return codeFrom(`${state}/rmi.rc.${id}`);
}

function logsCommand(request: DockerRequest): number {
  const { args, all } = request;
  log(`logs ${all}`);
  if (args.length !== LOGS_ARG_COUNT || args[1] !== "--tail") {
    return fail(`fake docker: bad logs arguments: ${all}`, 1);
  }
  const name = args[3];
  if (name === undefined) return fail(`fake docker: bad logs arguments: ${all}`, 1);
  if (!existsSync(`${state}/logs.${name}`)) return fail(`Error: No such container: ${name}`, 1);
  return cat(`${state}/logs.${name}`);
}

function isExecEnv(args: readonly string[]): boolean {
  return args.length === EXEC_ENV_ARG_COUNT && args[2] === "env";
}

function isExecShell(args: readonly string[]): boolean {
  return args.length === EXEC_SH_ARG_COUNT && args[2] === "sh" && args[3] === "-c";
}

function execEnv(name: string | undefined, all: string): number {
  if (name === undefined) return fail(`fake docker: unsupported exec: ${all}`, EXIT_BAD_ARGS);
  if (!existsSync(`${state}/env.${name}`)) return fail(`Error: No such container: ${name}`, 1);
  return cat(`${state}/env.${name}`);
}

function execCommand(request: DockerRequest): number {
  const { args, all } = request;
  log(`${all} [argc=${String(args.length)}]`);
  if (isExecEnv(args)) return execEnv(args[1], all);
  if (isExecShell(args)) {
    print(1, "fake sh -c output\n");
    return 0;
  }
  return fail(`fake docker: unsupported exec: ${all}`, EXIT_BAD_ARGS);
}

function portCommand(request: DockerRequest): number {
  const { args, all } = request;
  const name = args[1];
  if (args.length !== PORT_ARG_COUNT || name === undefined) {
    return fail(`fake docker: bad port arguments: ${all}`, 1);
  }
  if (!existsSync(`${state}/port.${name}`)) return fail(`Error: No such container: ${name}`, 1);
  return cat(`${state}/port.${name}`);
}

const DOCKER_HANDLERS: Record<string, (request: DockerRequest) => number> = {
  "--version": () => {
    print(1, "FAKE-DOCKER\n");
    return 0;
  },
  info: () => {
    log("info");
    return 0;
  },
  inspect: (request) => inspect(request.args.slice(1)),
  images: (request) => {
    log(`images TZ=${nonEmptyOr(process.env.TZ, "unset")} ${request.all}`);
    return cat(`${state}/images`);
  },
  rmi: rmiCommand,
  container: (request) => {
    log(`container ${request.all}`);
    if (
      request.all !== "container prune -f --filter label=com.docker.compose.project=memocards-prod"
    ) {
      return fail("fake docker: unscoped container cleanup", EXIT_BAD_ARGS);
    }
    print(1, "Total reclaimed space: 0B\n");
    return 0;
  },
  logs: logsCommand,
  exec: execCommand,
  port: portCommand,
  compose: (request) => compose(request.all),
};

function docker(args: string[]): number {
  const all = args.join(" ");
  const command = args[0] ?? "";
  const handler = Object.hasOwn(DOCKER_HANDLERS, command) ? DOCKER_HANDLERS[command] : undefined;
  if (handler === undefined) {
    return fail(`fake docker: unsupported command: ${all}`, EXIT_BAD_ARGS);
  }
  return handler({ args, all });
}

function main(): number {
  switch (tool) {
    case "docker":
      return docker(argv);
    case "df":
      print(
        1,
        `Filesystem     1G-blocks  Used Available Use% Mounted on\n/dev/fake           100G   10G       90G  10% ${nonEmptyOr(argv[1], "/")}\n`,
      );
      return 0;
    case "netstat":
      return fail("netstat: command not found", EXIT_NOT_FOUND);
    case "ss": {
      if (argv.join(" ") !== "-tlnp") {
        return fail(`fake ss: unsupported arguments: ${argv.join(" ")}`, 1);
      }
      print(1, "State  Recv-Q Send-Q Local Address:Port Peer Address:Port Process\n");
      const listen = read(`${state}/listen`);
      if (listen !== undefined) print(1, listen);
      return 0;
    }
    default:
      return fail(`fake-docker.ts: unknown tool: ${tool}`, EXIT_BAD_ARGS);
  }
}

process.exitCode = main();
