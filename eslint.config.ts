// ESLint for the whole repository: the shared standard, its folder structure and the strict rule for test options.
import { defineConfig } from "eslint/config";

import { testOptionsRule } from "./scripts/eslint-test-options.ts";
import { standardEslintConfig } from "./standards/eslint.ts";
import { layoutConfig } from "./standards/layout.ts";

export default defineConfig(
  {
    // Build output is local and never reaches Git.
    ignores: ["**/.DS_Store", "node_modules/**", ".gradle/**", "build/**"],
  },
  {
    // The Vaadin build writes these files; they stay outside Git.
    ignores: [
      "src/main/frontend/generated/**",
      "tsconfig.json",
      "types.d.ts",
      "vite.config.ts",
      "vite.generated.ts",
    ],
  },
  ...layoutConfig({ rootDir: import.meta.dirname }),
  ...standardEslintConfig({ rootDir: import.meta.dirname }),
  {
    // The root tsconfig.json belongs to the Vaadin build, so the scripts name their own project.
    files: ["**/*.ts"],
    languageOptions: { parserOptions: { projectService: false, project: "tsconfig.scripts.json" } },
  },
  {
    // Stricter than the standard: options of a test are an inline literal.
    files: ["scripts/**/*.test.ts"],
    plugins: { local: { rules: { "test-options": testOptionsRule } } },
    rules: { "local/test-options": "error" },
  },
);
