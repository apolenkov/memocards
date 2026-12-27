// Shared runtime of the scripts that package.json runs: output, temporary directories, cleanup on exit and on a
// signal, child processes, and the ok/FAIL helpers of the check scripts. Node runs these files directly (type stripping,
// no dependencies, no build step).
//
// Output goes through fs.writeSync, so nothing is lost or reordered when a script exits. On a signal (HUP, INT, TERM)
// the script waits for the child that runs at that moment;
// when that child has ended, the cleanup runs and the script ends by the same signal, as a bash script with an EXIT
// trap does.
import { spawn, type StdioOptions } from "node:child_process";
import {
  accessSync,
  closeSync,
  constants,
  mkdtempSync,
  openSync,
  readFileSync,
  rmSync,
  statSync,
  writeSync,
} from "node:fs";
import { constants as osConstants, tmpdir } from "node:os";
import { delimiter, join, resolve } from "node:path";

export const ROOT = resolve(import.meta.dirname, "../..");

export function source(path: string): string {
  return readFileSync(join(ROOT, path), "utf8");
}

const SHARED_BUFFER_BYTES = 4;
const WRITE_RETRY_WAIT_MS = 5;
const EXIT_COMMAND_NOT_FOUND = 127;
const EXIT_CANNOT_INVOKE = 126;
const SIGNAL_EXIT_OFFSET = 128;
const pause = new Int32Array(new SharedArrayBuffer(SHARED_BUFFER_BYTES));
function writeOnce(fd: number, buffer: Buffer): Buffer {
  try {
    return buffer.subarray(writeSync(fd, buffer));
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code !== "EAGAIN") throw error;
    Atomics.wait(pause, 0, 0, WRITE_RETRY_WAIT_MS);
    return buffer;
  }
}
function writeAll(fd: number, text: string): void {
  let buffer: Buffer = Buffer.from(text);
  while (buffer.length > 0) buffer = writeOnce(fd, buffer);
}
/** Writes text to stdout as it is. */
export function outRaw(text: string): void {
  writeAll(1, text);
}
/** Writes text to stderr as it is. */
function errRaw(text: string): void {
  writeAll(2, text);
}
/** Writes one line to stdout. */
export function out(line: string): void {
  writeAll(1, line + "\n");
}
/** Writes one line to stderr. */
export function err(line: string): void {
  writeAll(2, line + "\n");
}

const cleanups: (() => void)[] = [];
const cleanupState = { cleaned: false };
/** Registers a step that runs once, in reverse order of registration, when the script ends for any reason. */
export function onCleanup(step: () => void): void {
  cleanups.push(step);
}
function runCleanups(): void {
  if (cleanupState.cleaned) return;
  cleanupState.cleaned = true;
  for (const step of cleanups.reverse()) {
    try {
      step();
    } catch {
      /* a cleanup step must not stop the others */
    }
  }
}
process.on("exit", runCleanups);

/** Ends the script with the code after the cleanup. */
export function exit(code: number): never {
  runCleanups();
  process.exit(code);
}

interface SignalState {
  handler: ((signal: NodeJS.Signals) => void) | undefined;
  pending: NodeJS.Signals | undefined;
  current: ReturnType<typeof spawn> | undefined;
}
const signalState: SignalState = {
  handler: undefined,
  pending: undefined,
  current: undefined,
};
/** Replaces the default reaction to a signal. */
export function setSignalHandler(handler: (signal: NodeJS.Signals) => void): void {
  signalState.handler = handler;
}

function signalNumber(signal: NodeJS.Signals): number {
  const signals: Readonly<Record<string, number | undefined>> = osConstants.signals;
  return signals[signal] ?? 0;
}

function endBySignal(signal: NodeJS.Signals): never {
  runCleanups();
  process.removeAllListeners(signal);
  process.kill(process.pid, signal);
  process.exit(SIGNAL_EXIT_OFFSET + signalNumber(signal));
}
for (const signal of ["SIGHUP", "SIGINT", "SIGQUIT", "SIGTERM"] as const) {
  process.on(signal, () => {
    if (signalState.handler) {
      signalState.handler(signal);
      return;
    }
    signalState.pending ??= signal;
    // Like bash, wait for the running command and end after it, so a signal does not cut a deploy in half.
    if (!signalState.current) endBySignal(signal);
  });
}

/** A signal number as the exit status of a shell: 128 + n. */
export function signalStatus(signal: NodeJS.Signals | null): number {
  return SIGNAL_EXIT_OFFSET + (signal ? signalNumber(signal) : 0);
}

export interface RunOptions {
  cwd?: string;
  env?: NodeJS.ProcessEnv;
  stdio?: StdioOptions;
  input?: string;
}

interface ChildResult {
  rc: number;
  stdout: string;
}

interface ChildLaunch {
  program: string;
  args: string[];
  options: RunOptions;
  stdio: StdioOptions;
}

type FinishChild = (rc: number) => void;

interface SpawnErrorContext {
  program: string;
  stdio: StdioOptions;
  finish: FinishChild;
}

/** Runs a command and resolves its exit status (128 + n after a signal, 127 when it cannot start). */
export function run(command: string[], options: RunOptions = {}): Promise<number> {
  return runWithOutput(command, options).then((result) => result.rc);
}

function reportSpawnError(error: NodeJS.ErrnoException, context: SpawnErrorContext): void {
  // The message goes where the stderr of the command would go, as the shell prints it after the redirections.
  const message =
    error.code === "ENOENT"
      ? `${context.program}: command not found\n`
      : `${context.program}: ${error.message}\n`;
  const target = Array.isArray(context.stdio) ? context.stdio[2] : context.stdio;
  if (typeof target === "number") writeAll(target, message);
  else if (target !== "ignore") errRaw(message);
  context.finish(error.code === "ENOENT" ? EXIT_COMMAND_NOT_FOUND : EXIT_CANNOT_INVOKE);
}

function startChild(launch: ChildLaunch, done: (result: ChildResult) => void): void {
  const { program, args, options, stdio } = launch;
  const child = spawn(program, args, {
    cwd: options.cwd,
    env: options.env ?? process.env,
    stdio,
  });
  signalState.current = child;
  const chunks: Buffer[] = [];
  child.stdout?.on("data", (chunk: Buffer) => {
    chunks.push(chunk);
  });
  if (options.input !== undefined) child.stdin?.end(options.input);
  let settled = false;
  const finish = (rc: number): void => {
    if (settled) return;
    settled = true;
    if (signalState.current === child) signalState.current = undefined;
    if (signalState.pending) endBySignal(signalState.pending);
    done({ rc, stdout: Buffer.concat(chunks).toString("utf8") });
  };
  child.on("error", (error: NodeJS.ErrnoException) => {
    reportSpawnError(error, { program, stdio, finish });
  });
  child.on("close", (code, signal) => {
    finish(code ?? signalStatus(signal));
  });
}

function runWithOutput(command: string[], options: RunOptions): Promise<ChildResult> {
  const [program, ...args] = command;
  if (program === undefined) {
    return Promise.resolve({ rc: EXIT_COMMAND_NOT_FOUND, stdout: "" });
  }
  const stdio = options.stdio ?? "inherit";
  return new Promise((done) => {
    startChild({ program, args, options, stdio }, done);
  });
}

/** Runs a command with its stdout captured, like $(...): trailing newlines are dropped. stderr goes to stderr or a file. */
export async function capture(
  command: string[],
  options: RunOptions & { stderr?: string } = {},
): Promise<ChildResult> {
  const stderr = options.stderr ?? "inherit";
  const fd = stderr === "inherit" || stderr === "ignore" ? undefined : openSync(stderr, "w");
  try {
    const target = fd ?? (stderr === "ignore" ? "ignore" : "inherit");
    const result = await runWithOutput(command, { ...options, stdio: ["inherit", "pipe", target] });
    return { rc: result.rc, stdout: result.stdout.replace(/\n+$/, "") };
  } finally {
    if (fd !== undefined) closeSync(fd);
  }
}

/** Runs a command with stdout and stderr in one file, in the order they were written (cmd >file 2>&1). */
async function runToFile(
  command: string[],
  file: string,
  options: RunOptions = {},
): Promise<number> {
  const fd = openSync(file, "w");
  try {
    return await run(command, { ...options, stdio: ["inherit", fd, fd] });
  } finally {
    closeSync(fd);
  }
}

interface CaptureState {
  dir: string | undefined;
  count: number;
}
const captureState: CaptureState = { dir: undefined, count: 0 };
/** Runs a command like OUT="$(cmd 2>&1)": stdout and stderr in order, trailing newlines dropped. */
export async function runMerged(
  command: string[],
  options: RunOptions = {},
): Promise<{ rc: number; out: string }> {
  if (captureState.dir === undefined) {
    const dir = mkdtempSync(join(tmpdir(), "memocards-capture."));
    captureState.dir = dir;
    onCleanup(() => {
      rmSync(dir, { recursive: true, force: true });
    });
  }
  const file = join(captureState.dir, `out-${String(++captureState.count)}`);
  const rc = await runToFile(command, file, options);
  const text = readFileSync(file, "utf8");
  rmSync(file, { force: true });
  return { rc, out: text.replace(/\n+$/, "") };
}

/** A new temporary directory (mode 0700) that is removed when the script ends. */
export function makeWork(prefix = join(tmpdir(), "tmp.")): string {
  const dir = mkdtempSync(prefix);
  onCleanup(() => {
    rmSync(dir, { recursive: true, force: true });
  });
  return dir;
}

/** Non-empty string value or the fallback, like the shell parameter expansion ${NAME:-fallback}. */
export function nonEmptyOr(value: string | undefined, fallback: string): string {
  return value === undefined || value === "" ? fallback : value;
}
/** Environment value or the fallback, treating an empty value as unset. */
export function envOr(name: string, fallback: string): string {
  return nonEmptyOr(process.env[name], fallback);
}
/** command -v NAME: an executable file of that name on PATH. */
export function commandExists(name: string): boolean {
  if (name.includes("/")) return isExecutable(name);
  return (process.env.PATH ?? "")
    .split(delimiter)
    .some((dir) => isExecutable(join(dir || ".", name)));
}
export function isExecutable(path: string): boolean {
  try {
    accessSync(path, constants.X_OK);
    return statSync(path).isFile();
  } catch {
    return false;
  }
}
/** [ -f PATH ] */
export function isFile(path: string): boolean {
  try {
    return statSync(path).isFile();
  } catch {
    return false;
  }
}
/** The text of a file, or "" when it cannot be read (cat FILE 2>/dev/null). */
function readOr(path: string): string {
  try {
    return readFileSync(path, "utf8");
  } catch {
    return "";
  }
}
/** The lines of a text as grep and tail see them. */
export function lines(text: string): string[] {
  if (text === "") return [];
  const all = text.split("\n");
  if (all.at(-1) === "") all.pop();
  return all;
}
/** tail -N FILE >&2 */
export function tailFileToStderr(file: string, count: number): void {
  for (const line of lines(readOr(file)).slice(-count)) err(line);
}
export function sleep(ms: number): Promise<void> {
  return new Promise((done) => setTimeout(done, ms));
}
