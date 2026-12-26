import assert from "node:assert/strict";
import { createServer, type Server } from "node:http";
import { test } from "node:test";

import { demoHealthy } from "../lib/demo-health.ts";

const FALLBACK_MS = 5_000;

async function listen(server: Server): Promise<string> {
  await new Promise<void>((resolve, reject) => {
    server.once("error", reject);
    server.listen(0, "127.0.0.1", resolve);
  });
  const address = server.address();
  assert.ok(address && typeof address !== "string");
  return `http://127.0.0.1:${String(address.port)}`;
}

function close(server: Server): void {
  server.close();
  server.closeAllConnections();
}

await test("a hung health response cannot hold the demo probe indefinitely", async () => {
  const received: string[] = [];
  const server = createServer((request) => {
    received.push(request.url ?? "");
  });
  const url = await listen(server);
  const fallback = { fired: false };
  // The test itself cannot hang on the old implementation. Force the synthetic
  // server to close only if the actual curl request has not returned in time.
  const timer = setTimeout(() => {
    fallback.fired = true;
    close(server);
  }, FALLBACK_MS);
  try {
    assert.equal(await demoHealthy(url), false);
    assert.deepEqual(received, ["/actuator/health"]);
    assert.equal(fallback.fired, false, "the health probe depended on the fallback to return");
  } finally {
    clearTimeout(timer);
    close(server);
  }
});

await test("a successful health response still reports readiness and HTTP errors do not", async () => {
  const received: string[] = [];
  const server = createServer((request, response) => {
    received.push(request.url ?? "");
    response.writeHead(received.length === 1 ? 200 : 503).end();
  });
  const url = await listen(server);
  try {
    assert.equal(await demoHealthy(url), true);
    assert.equal(await demoHealthy(url), false);
    assert.deepEqual(received, ["/actuator/health", "/actuator/health"]);
  } finally {
    close(server);
  }
});
