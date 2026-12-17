// Shared helpers for the age-encrypted deployment files, used by ansible-secrets.ts and ansible-playbook.ts.
// Nothing here prints a secret.
import { commandExists, err, exit, isReadable } from "./lib-check.ts";

const state = { program: "script" };
// The name used in the messages: the basename of the script as it was invoked, as bash prints ${0##*/}.
export function setProgram(invoked: string): void {
  state.program = invoked.slice(invoked.lastIndexOf("/") + 1);
}

export function ageDie(message: string): never {
  err(`${state.program}: ${message}`);
  exit(2);
}

/**
 * The age identity to use. AGE_IDENTITY wins even when it does not exist, so a typo fails closed instead of silently
 * falling back to another key. Without it, the owner's private dotfiles key and the age default are tried.
 */
function ageIdentity(): string | undefined {
  const chosen = process.env.AGE_IDENTITY ?? "";
  if (chosen !== "") return chosen;
  const home = process.env.HOME ?? "";
  const candidates = [
    `${home}/.config/age/memocards.txt`,
    `${home}/.config/chezmoi/age-identity.txt`,
    `${home}/.config/age/keys.txt`,
  ];
  return candidates.find(isReadable);
}

export function ageRequireIdentity(): string {
  const identity = ageIdentity();
  if (identity === undefined)
    ageDie("no age identity found; set AGE_IDENTITY or create ~/.config/age/memocards.txt");
  if (!isReadable(identity)) ageDie(`age identity is not readable: ${identity}`);
  return identity;
}

export function ageRequireRecipients(file: string): void {
  if (!isReadable(file)) ageDie(`age recipients file is not readable: ${file}`);
}

export function ageRequireAge(): void {
  if (!commandExists("age")) ageDie("age is required (brew install age, or apt-get install age)");
}
