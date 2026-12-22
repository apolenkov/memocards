// Finds Ansible tasks whose shell text does not match the module that runs it.
//
// 1. A command task with shell syntax: $(...), ||, &&, |, ;, > or 2>.
//    ansible.builtin.command does not start a shell. It hands such text to the program as arguments, so
//      docker inspect --format=... name 2>/dev/null || echo "missing"
//    makes docker inspect the names "2>/dev/null", "||", "echo" and "missing" as well and exits with 1, and a task with
//    failed_when: false hides it. The health waits of deploy.yml and of the monitoring role, and three diagnostics tasks,
//    were broken this way. Use ansible.builtin.shell when a task needs a shell, or write the command without it.
//    A command that starts a shell itself is fine: in `docker exec NAME sh -c "a || b"` the quoted text is one argument of
//    sh. The quoted text after `sh -c` or `bash -c` is not read; the same operators outside the quotes are reported.
//    Text inside {{ }} and {% %} is not read either.
//    It is a net for the usual slips, not a parser. `||`, `&&`, `2>`, `>&` and `$(` are found anywhere in the line; a
//    single `|`, `>` or `>>` only with a space on both sides, and `;` only before a space or the end of the line. Text such as
//    `docker ps >/tmp/x`, `a;b`, `a|b`, a backtick, `<` or a single `&` is not found.
// 2. A shell task that uses bash syntax (pipefail, {1..30}, [[ ]], <( )) without `executable: /bin/bash`. Without it
//    Ansible runs /bin/sh, which is dash on Debian and Ubuntu: `set -o pipefail` stops the task and `{1..30}` is not expanded.
//
// Usage: npm run check:command-shell-syntax [-- file ...]
// Without arguments it checks every yml file under infrastructure/ansible except templates, inventory and secrets. It
// is a text check: it does not see a task that is built from a variable.
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

import { err, exit, out, ROOT } from "../lib/check.ts";
import { enterCallerFolder } from "../lib/npm.ts";

interface Finding {
  line: number;
  text: string;
}
type Scan = (lines: string[]) => Finding[];

const checkName = "check-command-shell-syntax";
const EXPECTED_COMMAND_FINDINGS = 6;
const EXPECTED_SHELL_FINDINGS = 3;
const commandModule = /^ *(?:- +)?(?:ansible\.builtin\.)?command:/;
const shellModule = /^ *(?:- +)?(?:ansible\.builtin\.)?shell:/;
const taskStart = /^ *- (?:name|ansible\.builtin\.[a-z_]+):/;
const bashExecutable = /^ *executable: *(?:\/usr)?\/bin\/bash *$/;
const commandOperators = /\|\||&&|2>|>&|\$\(| \| | >>? |;( |$)/;
const bashisms = /pipefail|\{[0-9]+\.\.[0-9]+\}|\[\[|<\(/;

interface ShellTask {
  isShell: boolean;
  hasBash: boolean;
  firstBashism: Finding | undefined;
}

function withoutJinja(line: string): string {
  return line.replace(/^ */, "").replace(/\{\{[^}]*\}\}/g, "J");
}

function lineIndent(line: string): number {
  return line.length - line.replace(/^ */, "").length;
}

function closesCommand(line: string, indent: number, current: number | undefined): boolean {
  return current !== undefined && indent !== line.length && indent <= current;
}

function commandIndentAfterLine(line: string, current: number | undefined): number | undefined {
  const indent = lineIndent(line);
  const active = closesCommand(line, indent, current) ? undefined : current;
  if (active !== undefined) return active;
  if (!commandModule.test(line)) return undefined;
  return indent + (/^ *- /.test(line) ? 2 : 0);
}

function commandText(line: string): string {
  return withoutJinja(line)
    .replace(/\{%[^%]*%\}/g, "")
    .replace(/(?:ba)?sh -c ("[^"]*"|'[^']*')/g, "sh -c Q");
}

function hasCommandShellSyntax(line: string): boolean {
  const text = commandText(line);
  return !text.startsWith("#") && commandOperators.test(text);
}

// A command task includes the module line and the more deeply indented lines below it.
function scanCommands(lines: string[]): Finding[] {
  const findings: Finding[] = [];
  let commandIndent: number | undefined;

  for (const [index, line] of lines.entries()) {
    commandIndent = commandIndentAfterLine(line, commandIndent);
    if (commandIndent !== undefined && hasCommandShellSyntax(line)) {
      findings.push({ line: index + 1, text: line });
    }
  }
  return findings;
}

function newShellTask(): ShellTask {
  return { isShell: false, hasBash: false, firstBashism: undefined };
}

function finishShellTask(findings: Finding[], task: ShellTask): void {
  if (task.isShell && !task.hasBash && task.firstBashism) findings.push(task.firstBashism);
}

function isBashismLine(line: string): boolean {
  const text = withoutJinja(line);
  return !text.startsWith("#") && bashisms.test(text);
}

function applyShellLine(task: ShellTask, line: string, lineNumber: number): ShellTask {
  const isShell = task.isShell || shellModule.test(line);
  const hasBash = task.hasBash || bashExecutable.test(line);
  const firstBashism =
    task.firstBashism ?? (isBashismLine(line) ? { line: lineNumber, text: line } : undefined);
  return { isShell, hasBash, firstBashism };
}

// Report the first bashism in each shell task unless that task names bash as its executable.
function scanShellTasks(lines: string[]): Finding[] {
  const findings: Finding[] = [];
  let task = newShellTask();

  for (const [index, line] of lines.entries()) {
    if (taskStart.test(line)) {
      finishShellTask(findings, task);
      task = newShellTask();
    }
    task = applyShellLine(task, line, index + 1);
  }
  finishShellTask(findings, task);
  return findings;
}

const commandSample = `- name: bad, command with a shell fallback
  ansible.builtin.command:
    cmd: docker inspect --format x name 2>/dev/null || echo "missing"
  register: a
- name: bad, inline value
  ansible.builtin.command: echo $(date)
- name: bad, the operators are outside the quotes of sh -c
  ansible.builtin.command:
    cmd: docker exec name sh -c "nc -zv db 5432" 2>&1 || echo "failed"
- name: bad, a pipe
  ansible.builtin.command: docker exec name env | grep DB_
- name: bad, a redirect
  ansible.builtin.command: docker ps > /tmp/ps.txt
- name: bad, two commands
  ansible.builtin.command: docker ps; echo done
- name: fine, shell module
  ansible.builtin.shell: docker inspect name 2>/dev/null || echo "missing"
  args:
    executable: /bin/bash
- name: fine, the shell is started by the command itself
  ansible.builtin.command:
    cmd: docker exec name sh -c "nc -zv db 5432 2>&1 || echo 'failed'"
- name: fine, a filter and a pipe inside a format argument
  ansible.builtin.command:
    cmd: docker exec {{ name | quote }} images --format {% raw %}{{.CreatedAt}}|{{.ID}}{% endraw %}
  register: b
  failed_when: b.rc != 0 and b.rc != 1`;
const shellSample = `- name: bad, pipefail under sh
  ansible.builtin.shell: |
    set -o pipefail
    docker ps | grep x
- name: bad, brace expansion under sh
  ansible.builtin.shell:
    cmd: |
      for i in {1..30}; do echo $i; done
- name: bad, an executable that is not bash
  ansible.builtin.shell:
    cmd: set -o pipefail; docker ps | grep x
    executable: /bin/sh
- name: fine, bash is named in args
  ansible.builtin.shell: |
    set -o pipefail
    docker ps | grep x
  args:
    executable: /bin/bash
- name: fine, bash is named next to cmd
  ansible.builtin.shell:
    cmd: for i in {1..30}; do echo $i; done
    executable: /bin/bash
- name: fine, plain shell text
  ansible.builtin.shell: docker ps | grep x`;

function scanFiles(files: string[], scan: Scan, advisory: string): boolean {
  const diagnostics = files.flatMap((file) => {
    const input = readFileSync(file === "-" ? 0 : file, "utf8");
    return scan(input.split("\n")).map(({ line, text }) => `${file}:${String(line)}: ${text}`);
  });
  if (diagnostics.length === 0) return false;

  err(diagnostics.join("\n"));
  err(`${checkName}: ${advisory}`);
  return true;
}

function selfTest(): boolean {
  const commandCount = scanCommands(commandSample.split("\n")).length;
  if (commandCount !== EXPECTED_COMMAND_FINDINGS) {
    err(
      `${checkName}: the self-test found ${String(commandCount)} line(s) of shell syntax in the command samples, expected ${String(EXPECTED_COMMAND_FINDINGS)}`,
    );
    return false;
  }
  const shellCount = scanShellTasks(shellSample.split("\n")).length;
  if (shellCount !== EXPECTED_SHELL_FINDINGS) {
    err(
      `${checkName}: the self-test found ${String(shellCount)} line(s) of bash syntax in the shell samples, expected ${String(EXPECTED_SHELL_FINDINGS)}`,
    );
    return false;
  }
  return true;
}

function main(files: string[]): number {
  if (!selfTest()) return 1;

  const badCommands = scanFiles(
    files,
    scanCommands,
    "shell syntax in a command task (see the lines above): use ansible.builtin.shell or drop the syntax",
  );
  const badShellTasks = scanFiles(
    files,
    scanShellTasks,
    "bash syntax in a shell task without executable (see the lines above): add executable: /bin/bash",
  );
  if (badCommands || badShellTasks) return 1;

  out(
    `${checkName}: no shell syntax in the command tasks and no unmarked bash syntax in the shell tasks of ${String(files.length)} file(s)`,
  );
  return 0;
}

function isDescendingDirectory(name: string): boolean {
  return name !== "templates" && name !== "inventory";
}

function childDefaultFiles(name: string, path: string): string[] {
  return isDescendingDirectory(name) ? defaultFiles(path) : [];
}

function isDefaultYaml(name: string): boolean {
  return name.endsWith(".yml") && !/^secrets.*\.yml$/.test(name);
}

// Every yml file under infrastructure/ansible except templates, inventory and secrets, sorted.
function defaultFiles(dir: string): string[] {
  const found: string[] = [];
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) found.push(...childDefaultFiles(entry.name, path));
    else if (isDefaultYaml(entry.name)) found.push(path);
  }
  return found;
}

function run(): number {
  try {
    enterCallerFolder("check:command-shell-syntax");
    const args = process.argv.slice(2);
    return main(args.length > 0 ? args : defaultFiles(join(ROOT, "infrastructure/ansible")).sort());
  } catch (error) {
    err(`${checkName}: ${error instanceof Error ? error.message : String(error)}`);
    return 2;
  }
}
exit(run());
