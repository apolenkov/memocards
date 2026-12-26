import { run } from "./check.ts";

export function demoHealthy(url: string): Promise<boolean> {
  return run(["curl", "-fsS", "--max-time", "2", `${url}/actuator/health`], {
    stdio: ["inherit", "ignore", "ignore"],
  }).then((rc) => rc === 0);
}
