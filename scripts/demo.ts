// One-command local demo: PostgreSQL in Docker + the application with demo data.
// Usage: make demo (or npm run demo). Stop: Ctrl+C, then `make demo-stop`.
// Needs JDK 21 and a running Docker engine. No secrets: values come from .env.example.
//
// .env is read as docker compose reads it (util.parseEnv: KEY=value lines, quotes, comments); its values override the
// environment, except a SERVER_PORT given on the command line. Once the application runs, Ctrl+C, TERM, an error or the
// end of the application print "Stopping application..." and stop it.
import { spawn } from "node:child_process";
import {
  closeSync,
  copyFileSync,
  mkdirSync,
  openSync,
  readdirSync,
  readFileSync,
  statSync,
} from "node:fs";
import { parseEnv } from "node:util";

import {
  capture,
  commandExists,
  envOr,
  err,
  exit,
  isExecutable,
  isFile,
  nonEmptyOr,
  onCleanup,
  out,
  outRaw,
  ROOT,
  run,
  runMerged,
  setSignalHandler,
  signalStatus,
  sleep,
  tailFileToStderr,
} from "./lib/check.ts";
import { demoHealthy } from "./lib/demo-health.ts";

const EXIT_COMMAND_NOT_FOUND = 127;
const HEALTH_ATTEMPTS = 120;
const HEALTH_DELAY_MS = 2000;
const TAIL_LINES = 40;

process.chdir(ROOT);
const quiet = { stdio: ["inherit", "ignore", "ignore"] as ("inherit" | "ignore")[] };

/** A command that must succeed; set -e ends the script with its status otherwise. */
async function must(command: string[]): Promise<void> {
  const rc = await run(command);
  if (rc !== 0) exit(rc);
}

// --- Java 21 (on macOS pick it via java_home, without touching the shell profile)
async function javaHomeFromSystem(): Promise<string | undefined> {
  if (!isExecutable("/usr/libexec/java_home")) return undefined;
  const found = await capture(["/usr/libexec/java_home", "-v", "21"], { stderr: "ignore" });
  return found.rc === 0 ? found.stdout : undefined;
}

async function javaHomeFromBrew(): Promise<string | undefined> {
  if (!commandExists("brew")) return undefined;
  // Homebrew formula openjdk@21 is keg-only and not visible to java_home
  const prefix = await capture(["brew", "--prefix", "openjdk@21"], { stderr: "ignore" });
  const home = `${prefix.stdout}/libexec/openjdk.jdk/Contents/Home`;
  return prefix.rc === 0 && isExecutable(`${home}/bin/java`) ? home : undefined;
}

async function javaHome(): Promise<string | undefined> {
  return (await javaHomeFromSystem()) ?? (await javaHomeFromBrew());
}
const home = await javaHome();
if (home !== undefined) process.env.JAVA_HOME = home;
const JAVA = process.env.JAVA_HOME ? `${process.env.JAVA_HOME}/bin/java` : "java";
const version = await runMerged([JAVA, "-version"]);
if (version.rc !== 0 || !version.out.includes('version "21')) {
  err("JDK 21 not found. Install Eclipse Temurin 21 or run: brew install openjdk@21");
  exit(1);
}

// --- tools required for port and health checks
for (const command of ["curl", "lsof"]) {
  if (!commandExists(command)) {
    err(`Required command not found: ${command}. Install it before running make demo.`);
    exit(1);
  }
}

// --- Docker
if ((await run(["docker", "info"], quiet)) !== 0) {
  err("Docker is not running. Start Docker Desktop or OrbStack (orb start) and retry.");
  exit(1);
}

// --- .env with local defaults
if (!isFile(".env")) {
  copyFileSync(".env.example", ".env");
  out("Created .env from .env.example");
}
const portArgument = envOr("SERVER_PORT", ""); // a port given on the command line wins over .env
Object.assign(process.env, parseEnv(readFileSync(".env", "utf8")));
const env = process.env;
const PORT = nonEmptyOr(portArgument, nonEmptyOr(env.SERVER_PORT, "8080"));
const URL = `http://localhost:${PORT}`;

// --- port must be free
const listening = (port: string | number): Promise<boolean> =>
  run(["lsof", "-nP", `-iTCP:${String(port)}`, "-sTCP:LISTEN"], quiet).then((rc) => rc === 0);
if (await listening(PORT)) {
  err(`Port ${PORT} is busy. Stop the process on it or run: SERVER_PORT=8081 make demo`);
  exit(1);
}

// --- database (if 5432 is taken by another local PostgreSQL, use the next free port)
const COMPOSE = [
  "docker",
  "compose",
  "-f",
  "docker-compose.yml",
  "-f",
  "docker-compose.dev.yml",
  "--profile",
  "dev",
];
async function mappedDbPort(): Promise<string> {
  const mapped = await capture([...COMPOSE, "port", "postgres", "5432"]);
  if (mapped.rc !== 0) exit(mapped.rc);
  return mapped.stdout
    .split("\n")
    .map((line) => line.replace(/.*:/, ""))
    .join("\n");
}
async function selectDbPort(initial: string): Promise<string> {
  if ((await capture([...COMPOSE, "ps", "-q", "postgres"], { stderr: "ignore" })).stdout !== "") {
    return mappedDbPort();
  }
  let dbPort = initial;
  while (await listening(dbPort)) dbPort = String(Number(dbPort) + 1);
  return dbPort;
}
const dbPort = await selectDbPort(nonEmptyOr(env.POSTGRES_PORT, "5432"));
env.POSTGRES_PORT = dbPort;
const DB_NAME = nonEmptyOr(env.DB_NAME, "memocards");
const DB_JDBC_URL = `jdbc:postgresql://localhost:${dbPort}/${DB_NAME}`;
out(`Starting PostgreSQL on 127.0.0.1:${dbPort}...`);
await must([...COMPOSE, "up", "-d", "postgres"]);
await must([process.execPath, "scripts/wait-postgres.ts", ...COMPOSE]);
out("PostgreSQL is ready.");

// --- application jar (production UI bundle, no dev tools)
out("Building application jar (first run takes a few minutes)...");
await must(["./gradlew", "bootJar", "-Pvaadin.productionMode=true", "--console=plain", "-q"]);
function isJarCandidate(path: string, name: string): boolean {
  return isFile(path) && !name.endsWith("-plain.jar");
}
function jarTimestamp(path: string, name: string): number {
  return isJarCandidate(path, name) ? statSync(path).mtimeMs : -1;
}
function isBetterJar(current: string, time: number, currentTime: number): boolean {
  return time >= 0 && (current === "" || time > currentTime);
}
function findApplicationJar(jars: readonly string[]): string {
  let jar = "";
  let jarTime = 0;
  for (const name of jars) {
    const path = `build/libs/${name}`;
    const time = jarTimestamp(path, name);
    if (isBetterJar(jar, time, jarTime)) {
      jar = path;
      jarTime = time;
    }
  }
  return jar;
}
const jars = (() => {
  try {
    return readdirSync("build/libs")
      .filter((name) => name.endsWith(".jar") && !name.startsWith("."))
      .sort();
  } catch {
    return [];
  }
})();
const jar = findApplicationJar(jars);
if (jar === "") {
  err("No application jar in build/libs");
  exit(1);
}

mkdirSync("logs", { recursive: true });
out(`Starting ${jar} ...`);
const log = openSync("logs/demo-console.log", "w");
// Detached, so INT and QUIT from the terminal reach only this script; stop() sends the application TERM.
const app = spawn(
  JAVA,
  [
    "-jar",
    jar,
    "--spring.profiles.active=prod,demo",
    `--spring.datasource.url=${DB_JDBC_URL}`,
    `--server.port=${PORT}`,
    "--server.address=127.0.0.1",
    "--vaadin.productionMode=true",
    "--vaadin.launch-browser=false",
    "--app.seed.demo.enabled=true",
  ],
  { detached: true, stdio: ["ignore", log, log] },
);
closeSync(log);
const appState: { status: number | undefined } = { status: undefined };
// The terminal does not reach the detached application, so every end of the script stops it.
onCleanup(() => {
  if (appState.status === undefined) app.kill();
});
const appEnded = new Promise<number>((done) => {
  app.on("error", (error) => {
    err(`${JAVA}: ${error.message}`);
    appState.status = EXIT_COMMAND_NOT_FOUND;
    done(EXIT_COMMAND_NOT_FOUND);
  });
  app.on("exit", (code, signal) => {
    appState.status = code ?? signalStatus(signal);
    done(appState.status);
  });
});

async function stopApplication(code: number): Promise<never> {
  out("");
  out("Stopping application...");
  if (appState.status === undefined) app.kill();
  await appEnded;
  exit(code);
}
const stopState: { ended: Promise<never> | undefined } = { ended: undefined };
/**
 * Stops the application and ends the script with the code of the first call. Later calls only wait: Ctrl+C under npm
 * sends INT twice, from the terminal and from npm, and the end of the application calls it once more.
 */
function stop(code: number): Promise<never> {
  stopState.ended ??= stopApplication(code);
  return stopState.ended;
}
setSignalHandler((signal) => {
  void stop(signalStatus(signal));
});

const healthy = (): Promise<boolean> => demoHealthy(URL);
async function ensureApplicationRunning(): Promise<void> {
  if (appState.status !== undefined) {
    err("Application exited. Last log lines:");
    tailFileToStderr("logs/demo-console.log", TAIL_LINES);
    await stop(1);
  }
}
async function failUnhealthy(): Promise<never> {
  err("Application did not become healthy, see logs/demo-console.log");
  return stop(1);
}
async function waitForHealth(): Promise<void> {
  for (let i = 0; i < HEALTH_ATTEMPTS; i++) {
    if (await healthy()) break;
    await ensureApplicationRunning();
    await sleep(HEALTH_DELAY_MS);
  }
  if (!(await healthy())) await failUnhealthy();
}
await waitForHealth();

outRaw(`
  Memocards is running: ${URL}

  Demo users:
    user@example.com  / ${nonEmptyOr(env.DEMO_USER_PASSWORD, "user")}
    admin@example.com / ${nonEmptyOr(env.DEMO_ADMIN_PASSWORD, "admin")}

  Logs: logs/demo-console.log (paths to private password reset files are logged there)
  Stop: Ctrl+C here, then "make demo-stop" to stop PostgreSQL (data volume is kept).

`);
await stop(await appEnded);
