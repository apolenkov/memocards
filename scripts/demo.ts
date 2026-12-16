// One-command local demo: PostgreSQL in Docker + the application with demo data.
// Usage: make demo   (or scripts/demo.sh). Stop: Ctrl+C, then `make demo-stop`.
// Needs JDK 21 and a running Docker engine. No secrets: values come from env.sample.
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
  err,
  exit,
  isExecutable,
  isFile,
  out,
  outRaw,
  ROOT,
  run,
  runMerged,
  setSignalHandler,
  signalStatus,
  sleep,
  tailFileToStderr,
} from "./lib-check.ts";

process.chdir(ROOT);
const quiet = { stdio: ["inherit", "ignore", "ignore"] as ("inherit" | "ignore")[] };

/** A command that must succeed; set -e ends the script with its status otherwise. */
async function must(command: string[]): Promise<void> {
  const rc = await run(command);
  if (rc !== 0) exit(rc);
}

// --- Java 21 (on macOS pick it via java_home, without touching the shell profile)
async function javaHome(): Promise<string | undefined> {
  if (isExecutable("/usr/libexec/java_home")) {
    const found = await capture(["/usr/libexec/java_home", "-v", "21"], { stderr: "ignore" });
    if (found.rc === 0) return found.stdout;
  }
  if (commandExists("brew")) {
    // Homebrew formula openjdk@21 is keg-only and not visible to java_home
    const prefix = await capture(["brew", "--prefix", "openjdk@21"], { stderr: "ignore" });
    const home = `${prefix.stdout}/libexec/openjdk.jdk/Contents/Home`;
    if (prefix.rc === 0 && isExecutable(`${home}/bin/java`)) return home;
  }
  return undefined;
}
const home = await javaHome();
if (home !== undefined) process.env.JAVA_HOME = home;
const JAVA = process.env.JAVA_HOME ? `${process.env.JAVA_HOME}/bin/java` : "java";
const version = await runMerged([JAVA, "-version"]);
if (version.rc !== 0 || !version.out.includes('version "21')) {
  err("JDK 21 not found. Install Eclipse Temurin 21 or run: brew install openjdk@21");
  exit(1);
}

// --- Docker
if ((await run(["docker", "info"], quiet)) !== 0) {
  err("Docker is not running. Start Docker Desktop or OrbStack (orb start) and retry.");
  exit(1);
}

// --- .env with local defaults
if (!isFile(".env")) {
  copyFileSync("env.sample", ".env");
  out("Created .env from env.sample");
}
const portArgument = process.env.SERVER_PORT || ""; // a port given on the command line wins over .env
Object.assign(process.env, parseEnv(readFileSync(".env", "utf8")));
const env = process.env;
const PORT = portArgument || env.SERVER_PORT || "8080";
const URL = `http://localhost:${PORT}`;

// --- port must be free
const listening = (port: string | number) =>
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
let dbPort = env.POSTGRES_PORT || "5432";
if ((await capture([...COMPOSE, "ps", "-q", "postgres"], { stderr: "ignore" })).stdout === "") {
  while (await listening(dbPort)) dbPort = String(Number(dbPort) + 1);
} else {
  const mapped = await capture([...COMPOSE, "port", "postgres", "5432"]);
  if (mapped.rc !== 0) exit(mapped.rc);
  dbPort = mapped.stdout
    .split("\n")
    .map((line) => line.replace(/.*:/, ""))
    .join("\n");
}
env.POSTGRES_PORT = dbPort;
const DB_NAME = env.DB_NAME || "memocards";
const DB_JDBC_URL = `jdbc:postgresql://localhost:${dbPort}/${DB_NAME}`;
out(`Starting PostgreSQL on 127.0.0.1:${dbPort}...`);
await must([...COMPOSE, "up", "-d", "postgres"]);
while (
  (await run(
    [
      ...COMPOSE,
      "exec",
      "-T",
      "postgres",
      "pg_isready",
      "-U",
      env.DB_USER || "memocards_user",
      "-d",
      DB_NAME,
    ],
    quiet,
  )) !== 0
) {
  await sleep(1000);
}
out("PostgreSQL is ready.");

// --- application jar (production UI bundle, no dev tools)
out("Building application jar (first run takes a few minutes)...");
await must(["./gradlew", "bootJar", "-Pvaadin.productionMode=true", "--console=plain", "-q"]);
let jar = "";
let jarTime = 0;
const jars = (() => {
  try {
    return readdirSync("build/libs")
      .filter((name) => name.endsWith(".jar") && !name.startsWith("."))
      .sort();
  } catch {
    return [];
  }
})();
for (const name of jars) {
  const path = `build/libs/${name}`;
  if (!isFile(path) || name.endsWith("-plain.jar")) continue;
  const time = statSync(path).mtimeMs;
  if (jar === "" || time > jarTime) {
    jar = path;
    jarTime = time;
  }
}
if (jar === "") {
  err("No application jar in build/libs");
  exit(1);
}

mkdirSync("logs", { recursive: true });
out(`Starting ${jar} ...`);
const log = openSync("logs/demo-console.log", "w");
// Like a bash background job, the application ignores INT and QUIT from the terminal; stop() sends it TERM.
const app = spawn(
  "/bin/sh",
  [
    "-c",
    'trap "" INT QUIT; exec "$0" "$@"',
    JAVA,
    "-jar",
    jar,
    "--spring.profiles.active=prod,demo",
    `--spring.datasource.url=${DB_JDBC_URL}`,
    `--server.port=${PORT}`,
    "--vaadin.productionMode=true",
    "--vaadin.launch-browser=false",
    "--app.seed.demo.enabled=true",
  ],
  { stdio: ["ignore", log, log] },
);
closeSync(log);
let appStatus: number | undefined;
const appEnded = new Promise<number>((done) => {
  app.on("error", (error) => {
    err(`${JAVA}: ${error.message}`);
    appStatus = 127;
    done(127);
  });
  app.on("exit", (code, signal) => {
    appStatus = code ?? signalStatus(signal);
    done(appStatus);
  });
});

/** Stops the application and ends the script with the code. */
async function stop(code: number): Promise<never> {
  out("");
  out("Stopping application...");
  if (appStatus === undefined) app.kill();
  await appEnded;
  exit(code);
}
setSignalHandler((signal) => {
  void stop(signalStatus(signal));
});

const healthy = () => run(["curl", "-fsS", `${URL}/actuator/health`], quiet).then((rc) => rc === 0);
for (let i = 0; i < 120; i++) {
  if (await healthy()) break;
  if (appStatus !== undefined) {
    err("Application exited. Last log lines:");
    tailFileToStderr("logs/demo-console.log", 40);
    await stop(1);
  }
  await sleep(2000);
}
if (!(await healthy())) {
  err("Application did not become healthy, see logs/demo-console.log");
  await stop(1);
}

outRaw(`
  Memocards is running: ${URL}

  Demo users:
    user@example.com  / ${env.DEMO_USER_PASSWORD || "user"}
    admin@example.com / ${env.DEMO_ADMIN_PASSWORD || "admin"}

  Logs: logs/demo-console.log (password reset links are written there)
  Stop: Ctrl+C here, then "make demo-stop" to stop PostgreSQL (data volume is kept).

`);
await stop(await appEnded);
