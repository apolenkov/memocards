// The bridge between "npm run NAME -- ARGS" and the scripts that take arguments.
import { err, exit } from "./check.ts";

const EXIT_USAGE = 2;

/**
 * Returns to the folder the npm command was called from: npm starts a script in the folder of package.json, where a
 * relative path of the caller would miss its file. A script started by node itself is already there.
 *
 * Without "--" npm keeps the options for itself: "npm run ansible:playbook deploy.yml --check" would deploy for real.
 * npm leaves a kept option in the environment as npm_config_NAME, so the named options are refused here.
 * A short option leaves no such trace (-C and -e) or the name of another option (-l and -t), so it is not refused.
 */
export function enterCallerFolder(command: string, options: readonly string[] = []): void {
  if (process.env.npm_lifecycle_event !== command) return;
  const kept = options.find(
    (option) => process.env[`npm_config_${option.replaceAll("-", "_")}`] !== undefined,
  );
  if (kept !== undefined) {
    err(`${command}: npm kept --${kept} for itself; put -- first: npm run ${command} -- ARGUMENTS`);
    exit(EXIT_USAGE);
  }
  process.chdir(process.env.INIT_CWD ?? ".");
}

/** The command line of an npm script in the repository at root, without the lines npm prints before the output. */
export function npmCommand(root: string, command: string): string[] {
  return ["npm", "--prefix", root, "run", "--silent", command, "--"];
}
