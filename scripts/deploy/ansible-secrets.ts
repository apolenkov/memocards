// Creates, edits and checks the age-encrypted deployment files; see USAGE below. It never prints a secret and never takes
// one as a command line argument: values go through $EDITOR into a private temporary file.
//
// Plain text lives only in a private temporary directory (mode 0700, files 0600 under umask 077) that is removed on exit
// and on HUP, INT or TERM; on a signal the script waits for the running child (age, the editor, python3).
import {
  chmodSync,
  copyFileSync,
  mkdtempSync,
  readFileSync,
  renameSync,
  rmSync,
  unlinkSync,
} from "node:fs";
import { join } from "node:path";

import {
  ageDie,
  ageRequireAge,
  ageRequireIdentity,
  ageRequireRecipients,
  setProgram,
} from "../lib/age.ts";
import {
  envOr,
  exit,
  isFile,
  isReadable,
  onCleanup,
  out,
  outRaw,
  ROOT,
  run,
} from "../lib/check.ts";
import { enterCallerFolder } from "../lib/npm.ts";

const PRIVATE_DIR_MODE = 0o700;
const PRIVATE_FILE_MODE = 0o600;
const PUBLIC_FILE_MODE = 0o644;
const PRIVATE_UMASK = 0o077;

const USAGE = `Creates, edits and checks the age-encrypted deployment files. It never prints a secret and never takes one as a
command line argument: values go through $EDITOR into a private temporary file.

Usage:
  npm run ansible:secrets -- edit [--file PATH] [--template PATH]
  npm run ansible:secrets -- check [--file PATH]
  npm run ansible:secrets -- encrypt IN OUT
  npm run ansible:secrets -- recipients

The -- is required: without it npm keeps the options for itself.

Defaults: --file infrastructure/ansible/secrets.yml.age, --template infrastructure/ansible/secrets.yml.example.
The age identity comes from AGE_IDENTITY, else ~/.config/age/memocards.txt, else the chezmoi identity, else
~/.config/age/keys.txt. The recipients file comes from MEMOCARDS_AGE_RECIPIENTS, else
infrastructure/ansible/age-recipients.txt.`;

const COMMAND = "ansible:secrets";
const argv = process.argv.slice(2);
setProgram(COMMAND);
enterCallerFolder(COMMAND, ["file", "template"]);

const ANSIBLE_DIR = join(ROOT, "infrastructure/ansible");
const DEFAULT_FILE = envOr("MEMOCARDS_SECRETS_AGE", join(ANSIBLE_DIR, "secrets.yml.age"));
const DEFAULT_TEMPLATE = join(ANSIBLE_DIR, "secrets.yml.example");
const RECIPIENTS = envOr("MEMOCARDS_AGE_RECIPIENTS", join(ANSIBLE_DIR, "age-recipients.txt"));

const REQUIRED = [
  "secret_db_password",
  "secret_grafana_admin_password",
  "secret_duckdns_token",
  "secret_demo_admin_password",
  "secret_demo_user_password",
  "secret_test_user_password",
];

const temporary = { dir: "", file: "" };
onCleanup(() => {
  if (temporary.dir) rmSync(temporary.dir, { recursive: true, force: true });
  if (temporary.file) rmSync(temporary.file, { force: true });
});

// Validates a YAML file without printing its values: python3 with PyYAML reads it.
const VALIDATE = `import sys

try:
    import yaml
except ImportError:
    print("error: PyYAML is required (it comes with ansible-core; install it with pip if missing)", file=sys.stderr)
    raise SystemExit(2)

path, mode, *required = sys.argv[1:]
try:
    with open(path, encoding="utf-8") as handle:
        data = yaml.safe_load(handle)
except OSError as error:
    print(f"error: cannot read {path}: {error}", file=sys.stderr)
    raise SystemExit(1)
except yaml.YAMLError as error:
    print(f"error: {path} is not valid YAML: {error}", file=sys.stderr)
    raise SystemExit(1)

if data is None:
    print(f"error: {path} is empty", file=sys.stderr)
    raise SystemExit(1)
if not isinstance(data, dict):
    print(f"error: {path} must contain a mapping of names to values", file=sys.stderr)
    raise SystemExit(1)

if mode == "secrets":
    missing = [key for key in required if key not in data]
    empty = [key for key in required if key in data and (data[key] is None or str(data[key]).strip() == "")]
    placeholders = [
        key
        for key, value in data.items()
        if isinstance(value, str)
        and any(marker in value.lower() for marker in ("your_", "changeme", "placeholder", "example_"))
    ]
    problems = []
    if missing:
        problems.append("missing: " + ", ".join(missing))
    if empty:
        problems.append("empty: " + ", ".join(empty))
    if placeholders:
        problems.append("placeholders: " + ", ".join(placeholders))
    if problems:
        print("error: " + path + ": " + "; ".join(problems), file=sys.stderr)
        raise SystemExit(1)
    print(f"ok: {len(required)} required secrets present in {path}")
else:
    print(f"ok: {path} is valid YAML")
`;

/** Validates file as "secrets" or "yaml"; a failure ends the script with the status of python3, as set -e does. */
async function validateYaml(path: string, mode: "secrets" | "yaml"): Promise<void> {
  const rc = await run(["python3", "-", path, mode, ...REQUIRED], {
    stdio: ["pipe", "inherit", "inherit"],
    input: VALIDATE,
  });
  if (rc !== 0) exit(rc);
}

/** A private temporary directory: mode 0700, and files created after it get 0600. */
function privateDir(kind: string): string {
  const dir = mkdtempSync(`${envOr("TMPDIR", "/tmp")}/memocards-${kind}.`);
  chmodSync(dir, PRIVATE_DIR_MODE);
  process.umask(PRIVATE_UMASK);
  return dir;
}

/** mv SOURCE TARGET, also across file systems. */
function move(source: string, target: string): void {
  try {
    renameSync(source, target);
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code !== "EXDEV") throw error;
    copyFileSync(source, target);
    chmodSync(target, PUBLIC_FILE_MODE);
    unlinkSync(source);
  }
}

/** Runs a command that must succeed; a failure ends the script with its status, as set -e does. */
async function must(command: string[]): Promise<void> {
  const rc = await run(command);
  if (rc !== 0) exit(rc);
}

interface OptionContext {
  allowed: readonly string[];
  command: string;
}

interface OptionPair {
  name: string;
  value: string;
}

function parseOption(
  args: readonly string[],
  index: number,
  context: OptionContext,
): OptionPair | undefined {
  const name = args[index];
  if (name === undefined) return undefined;
  if (!context.allowed.includes(name)) ageDie(`unknown argument for ${context.command}: ${name}`);
  const value = args[index + 1];
  if (value === undefined) ageDie(`${name} needs a path`);
  return { name, value };
}

/** Reads --file and --template options; allowed names the options of the command. */
function options(args: string[], allowed: string[], command: string): Record<string, string> {
  const found: Record<string, string> = {};
  for (let i = 0; i < args.length; i += 2) {
    const pair = parseOption(args, i, { allowed, command });
    if (pair === undefined) ageDie(`${command} needs an option`);
    found[pair.name] = pair.value;
  }
  return found;
}

async function preparePlain(file: string, template: string, plain: string): Promise<void> {
  if (isFile(file)) {
    const identity = ageRequireIdentity();
    if ((await run(["age", "--decrypt", "--identity", identity, "--output", plain, file])) !== 0) {
      ageDie(`cannot decrypt ${file} with ${identity}`);
    }
    return;
  }
  if (!isReadable(template)) ageDie(`no file at ${file} and no template at ${template}`);
  copyFileSync(template, plain);
  chmodSync(plain, PRIVATE_FILE_MODE);
}

function editorWords(): string[] {
  // $EDITOR is split into words, as the shell does with an unquoted variable.
  return envOr("EDITOR", "vi")
    .split(/[ \t\n]+/)
    .filter((word) => word !== "");
}

function validationMode(file: string): "secrets" | "yaml" {
  const name = file.slice(file.replace(/\/+$/, "").lastIndexOf("/") + 1);
  return name.startsWith("secrets") ? "secrets" : "yaml";
}

async function encryptTo(input: string, output: string): Promise<void> {
  await must(["age", "--encrypt", "--recipients-file", RECIPIENTS, "--output", output, input]);
  chmodSync(output, PUBLIC_FILE_MODE);
}

async function cmdEdit(args: string[]): Promise<void> {
  const chosen = options(args, ["--file", "--template"], "edit");
  const file = chosen["--file"] ?? DEFAULT_FILE;
  const template = chosen["--template"] ?? DEFAULT_TEMPLATE;
  ageRequireAge();
  ageRequireRecipients(RECIPIENTS);

  const work = privateDir("edit");
  temporary.dir = work;
  const plain = join(work, "plain");
  await preparePlain(file, template, plain);
  const editor = editorWords();
  if ((await run([...editor, plain])) !== 0) {
    ageDie(`editor exited with an error; ${file} is unchanged`);
  }
  await validateYaml(plain, validationMode(file));

  const output = join(work, "output.age");
  await encryptTo(plain, output);
  move(output, file);
  out(`ok: updated ${file}`);
}

async function cmdCheck(args: string[]): Promise<void> {
  const file = options(args, ["--file"], "check")["--file"] ?? DEFAULT_FILE;
  ageRequireAge();
  if (!isFile(file))
    ageDie(
      `no age-encrypted file at ${file}; create it with: npm run ${COMMAND} -- edit --file ${file}`,
    );

  const identity = ageRequireIdentity();
  const work = privateDir("secrets");
  temporary.dir = work;
  const plain = join(work, "plain");
  if ((await run(["age", "--decrypt", "--identity", identity, "--output", plain, file])) !== 0) {
    ageDie(`cannot decrypt ${file} with ${identity}`);
  }
  // check is for the production secrets file; its name is not part of the contract, so a copy with a test name
  // still gets the secret rules.
  await validateYaml(plain, "secrets");
}

async function cmdEncrypt(args: string[]): Promise<void> {
  if (args.length !== 2) ageDie("encrypt needs IN and OUT");
  const input = args[0];
  const output = args[1];
  if (input === undefined || output === undefined) ageDie("encrypt needs IN and OUT");
  ageRequireAge();
  ageRequireRecipients(RECIPIENTS);
  if (!isFile(input)) ageDie(`no file at ${input}`);
  await validateYaml(input, "yaml");

  const temp = `${output}.tmp.${String(process.pid)}`;
  temporary.file = temp;
  await encryptTo(input, temp);
  move(temp, output);
  temporary.file = "";
  out(`ok: wrote ${output}`);
}

function cmdRecipients(): void {
  ageRequireRecipients(RECIPIENTS);
  outRaw(readFileSync(RECIPIENTS, "utf8"));
}

const [command = "", ...rest] = argv;
switch (command) {
  case "edit":
    await cmdEdit(rest);
    break;
  case "check":
    await cmdCheck(rest);
    break;
  case "encrypt":
    await cmdEncrypt(rest);
    break;
  case "recipients":
    cmdRecipients();
    break;
  case "-h":
  case "--help":
  case "help":
  case "":
    out(USAGE);
    break;
  default:
    ageDie(`unknown command: ${command} (use edit, check, encrypt or recipients)`);
}
exit(0);
