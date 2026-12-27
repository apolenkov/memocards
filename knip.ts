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
  // package.json names the scripts and most tests; the database wait is called from Make and the demo.
  entry: [
    "scripts/wait-postgres.ts",
    // The Gradle resource task invokes this build entry.
    "scripts/build-label.ts",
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
