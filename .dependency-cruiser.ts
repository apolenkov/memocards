// Rules of module dependencies for dependency-cruiser: the shared layers and the script libraries below entry scripts.
import type { IConfiguration } from "dependency-cruiser";

import { standardLayerRules } from "./standards/layout.ts";

const config: IConfiguration = {
  forbidden: [
    ...standardLayerRules,
    {
      name: "no-type-cycles",
      severity: "error",
      comment: "Stricter than the standard: scripts form no cycles, not even through types.",
      from: {},
      to: { circular: true },
    },
    {
      name: "libs-without-entries",
      severity: "error",
      comment: "Shared script libraries import only other shared libraries, not entries or tests.",
      from: { path: "^scripts/lib/", pathNot: "\\.test\\.ts$" },
      // The fake docker lies next to its writer, but it is a program of its own.
      to: { path: ["^scripts/(?!lib/)", "^scripts/lib/(?:fake-docker|[^/]+\\.test)\\.ts$"] },
    },
  ],
  options: {
    tsPreCompilationDeps: true,
    tsConfig: { fileName: "tsconfig.scripts.json" },
    doNotFollow: { path: "node_modules" },
  },
};

export default config;
