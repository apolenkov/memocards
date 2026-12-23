// The bridge between "npm run NAME -- ARGS" and the scripts that take files.

/**
 * Returns to the folder the npm command was called from: npm starts a script in the folder of package.json, where a
 * relative path of the caller would miss its file. A script started by node itself is already there.
 */
export function enterCallerFolder(command: string): void {
  if (process.env.npm_lifecycle_event === command) process.chdir(process.env.INIT_CWD ?? ".");
}
