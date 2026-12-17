// Rules of module dependencies for dependency-cruiser: shared script libraries sit below entry scripts and tests.
import type { IConfiguration } from "dependency-cruiser";

const config: IConfiguration = {
  forbidden: [
    {
      name: "no-circular",
      severity: "error",
      comment: "Modules form no dependency cycles.",
      from: {},
      to: { circular: true },
    },
    {
      name: "libs-without-entries",
      severity: "error",
      comment: "Shared script libraries import only other shared libraries, not entries or tests.",
      from: { path: "^scripts/lib-[^/]+\\.ts$" },
      to: { path: "^scripts/(?!lib-)" },
    },
    {
      name: "code-without-tests",
      severity: "error",
      comment: "Working code does not import a test.",
      from: { pathNot: String.raw`\.test\.ts$` },
      to: { path: String.raw`\.test\.ts$` },
    },
  ],
  options: {
    tsPreCompilationDeps: true,
    tsConfig: { fileName: "tsconfig.scripts.json" },
    doNotFollow: { path: "node_modules" },
  },
};

export default config;
