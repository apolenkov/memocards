// Finds the commands that run ansible-core and ansible-playbook: from PATH, else uvx, else pipx.
//
// ANSIBLE_CORE_SPEC (for example "ansible-core==2.16.*") runs a chosen version through uvx or pipx even when ansible is
// on PATH. The default is ansible-core>=2.15, the floor of infrastructure/ansible/requirements.txt. With uvx, UV_PYTHON
// picks the interpreter, for a version that does not run on the newest Python.
import { capture, commandExists, err, exit, out } from "./lib-check.ts";

export type Ansible = { ansible: string[]; playbook: string[] };

/** Picks the commands and prints them with the version; name is the calling script, used in messages. */
export async function findAnsible(name: string): Promise<Ansible> {
  const chosen = process.env.ANSIBLE_CORE_SPEC ?? "";
  const spec = chosen || "ansible-core>=2.15";
  let found: Ansible;
  if (chosen === "" && commandExists("ansible")) {
    found = { ansible: ["ansible"], playbook: ["ansible-playbook"] };
  } else if (commandExists("uvx")) {
    found = { ansible: ["uvx", "--from", spec, "ansible"], playbook: ["uvx", "--from", spec, "ansible-playbook"] };
  } else if (commandExists("pipx")) {
    found = { ansible: ["pipx", "run", "--spec", spec, "ansible"], playbook: ["pipx", "run", "--spec", spec, "ansible-playbook"] };
  } else {
    err(`${name}: ansible, uvx or pipx is required`);
    exit(2);
  }
  const version = (await capture([...found.ansible, "--version"], { stderr: "ignore" })).stdout.split("\n")[0];
  out(`${name}: ansible command: ${found.ansible.join(" ")} (${version || "version unknown"})`);
  return found;
}
