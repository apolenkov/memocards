// Knip configuration: files and exports used by the TypeScript scripts and their quality checks.
import type { KnipConfig } from "knip";

const FRONTEND_DEPENDENCIES = [
  "@babel/core",
  "@babel/plugin-transform-react-jsx-development",
  "@babel/preset-react",
  "@babel/types",
  "@preact/signals-react",
  "@preact/signals-react-transform",
  "@rolldown/plugin-babel",
  "@rollup/plugin-replace",
  "@rollup/pluginutils",
  "@types/react",
  "@types/react-dom",
  "@vaadin/aura",
  "@vaadin/common-frontend",
  "@vaadin/react-components",
  "@vaadin/vaadin-development-mode-detector",
  "@vaadin/vaadin-lumo-styles",
  "@vaadin/vaadin-themable-mixin",
  "@vaadin/vaadin-usage-statistics",
  "@vitejs/plugin-react",
  "date-fns",
  "lit",
  "magic-string",
  "react",
  "react-dom",
  "react-router",
  "rollup-plugin-brotli",
  "rollup-plugin-visualizer",
  "strip-css-comments",
  "transform-ast",
  "vite",
  "vite-plugin-checker",
];

const config: KnipConfig = {
  // package.json names the other scripts and the tests. The deploy commands are run by hand with node, and the fake docker
  // is started by the path in make-fake-docker.ts.
  entry: [
    "scripts/deploy/ansible-playbook.ts",
    "scripts/deploy/ansible-secrets.ts",
    "scripts/lib/fake-docker.ts",
    "scripts/wait-postgres.ts",
    // The programmatic Node runner discovers these files by glob.
    "scripts/**/*.test.ts",
  ],
  project: ["*.ts", "scripts/**/*.ts", "standards/**/*.ts"],
  // The copy of the shared standard is pinned by its hash; the source repository uses all its exports.
  ignoreIssues: { "standards/**": ["exports"] },
  // These packages belong to the Vaadin frontend build driven by Gradle, not to the TypeScript scripts.
  ignoreDependencies: FRONTEND_DEPENDENCIES,
};

export default config;
