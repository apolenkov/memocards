// The fake docker, df, netstat and ss of the check scripts. lib-fake-docker.ts puts small executables named after them on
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
//   docker container prune -f                prints a reclaimed-space line
//   docker logs --tail N NAME                prints state/logs.NAME, or an error and rc 1 when there is no such file
//   docker exec NAME env                     prints state/env.NAME, or an error and rc 1 when there is no such file
//   docker exec NAME sh -c SCRIPT            exactly these five arguments: SCRIPT must arrive as one argument. Prints a
//                                            line and logs the number of arguments. Any other exec exits 125.
//   docker compose ...                       logs APP_IMAGE and the .env and docker-compose.yml found in the working
//                                            directory at that moment; exits with state/compose.rc (default 0)
//   df -BG PATH                              prints a table with 90G available
//   netstat                                  is not installed: "command not found", rc 127, as on a minimal server
//   ss -tlnp                                 prints a header and the lines of state/listen (none: only the header)
// Every docker call except --version is logged to state/calls.log. Nothing here reaches a real docker.
import { appendFileSync, existsSync, readFileSync, writeFileSync, writeSync } from "node:fs";

const [tool = "", ...argv] = process.argv.slice(2);
const state = process.env.FAKE_DIR ?? "";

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

function inspect(args: string[]): number {
  let format = "";
  const names: string[] = [];
  for (let i = 0; i < args.length; i++) {
    const arg = args[i];
    if (arg === undefined) continue;
    if (arg === "--format") {
      if (i + 1 >= args.length) return fail("fake docker: --format needs a value", 1);
      const value = args[i + 1];
      if (value === undefined) return fail("fake docker: --format needs a value", 1);
      format = value;
      i++;
    } else if (arg.startsWith("--format=")) {
      format = arg.slice("--format=".length);
    } else if (arg.startsWith("-")) {
      return fail(`fake docker: unsupported inspect option: ${arg}`, 1);
    } else {
      names.push(arg);
    }
  }
  const name = names[0];
  if (format === "" || name === undefined)
    return fail("fake docker: inspect needs --format and a name", 1);
  const kind = formats[format];
  if (kind === undefined) return fail(`fake docker: unknown inspect format: ${format}`, 1);
  log(`inspect ${kind} ${name}`);
  let rc = answer(`${kind}.${name}`) === 0 ? 0 : 1;
  for (const extra of names.slice(1)) {
    if (extra === "") continue;
    print(2, `Error: No such object: ${extra}\n`);
    rc = 1;
  }
  return rc;
}

function fail(message: string, code: number): number {
  print(2, message + "\n");
  return code;
}

function compose(all: string): number {
  const image = process.env.APP_IMAGE || "unset";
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

function docker(args: string[]): number {
  const all = args.join(" ");
  switch (args[0] ?? "") {
    case "--version":
      print(1, "FAKE-DOCKER\n");
      return 0;
    case "info":
      log("info");
      return 0;
    case "inspect":
      return inspect(args.slice(1));
    case "images":
      log(`images TZ=${process.env.TZ || "unset"} ${all}`);
      return cat(`${state}/images`);
    case "rmi": {
      if (args.length !== 3 || args[1] !== "-f")
        return fail(`fake docker: bad rmi arguments: ${all}`, 125);
      const id = args[2];
      if (id === undefined) return fail(`fake docker: bad rmi arguments: ${all}`, 125);
      log(`rmi ${id}`);
      return codeFrom(`${state}/rmi.rc.${id}`);
    }
    case "container":
      log(`container ${all}`);
      print(1, "Total reclaimed space: 0B\n");
      return 0;
    case "logs": {
      log(`logs ${all}`);
      if (args.length !== 4 || args[1] !== "--tail")
        return fail(`fake docker: bad logs arguments: ${all}`, 1);
      const name = args[3];
      if (name === undefined) return fail(`fake docker: bad logs arguments: ${all}`, 1);
      if (!existsSync(`${state}/logs.${name}`)) return fail(`Error: No such container: ${name}`, 1);
      return cat(`${state}/logs.${name}`);
    }
    case "exec": {
      log(`${all} [argc=${String(args.length)}]`);
      if (args.length === 3 && args[2] === "env") {
        const name = args[1];
        if (name === undefined) return fail(`fake docker: unsupported exec: ${all}`, 125);
        if (!existsSync(`${state}/env.${name}`))
          return fail(`Error: No such container: ${name}`, 1);
        return cat(`${state}/env.${name}`);
      }
      if (args.length === 5 && args[2] === "sh" && args[3] === "-c") {
        print(1, "fake sh -c output\n");
        return 0;
      }
      return fail(`fake docker: unsupported exec: ${all}`, 125);
    }
    case "compose":
      return compose(all);
    default:
      return fail(`fake docker: unsupported command: ${all}`, 125);
  }
}

function main(): number {
  switch (tool) {
    case "docker":
      return docker(argv);
    case "df":
      print(
        1,
        `Filesystem     1G-blocks  Used Available Use% Mounted on\n/dev/fake           100G   10G       90G  10% ${argv[1] || "/"}\n`,
      );
      return 0;
    case "netstat":
      return fail("netstat: command not found", 127);
    case "ss": {
      if (argv.join(" ") !== "-tlnp")
        return fail(`fake ss: unsupported arguments: ${argv.join(" ")}`, 1);
      print(1, "State  Recv-Q Send-Q Local Address:Port Peer Address:Port Process\n");
      const listen = read(`${state}/listen`);
      if (listen !== undefined) print(1, listen);
      return 0;
    }
    default:
      return fail(`fake-docker.ts: unknown tool: ${tool}`, 125);
  }
}

process.exitCode = main();
