// ESLint for the repository: JavaScript recommended, strict type-aware TypeScript rules and English comments.
import js from "@eslint/js";
import { defineConfig } from "eslint/config";
import sonarjs from "eslint-plugin-sonarjs";
import tseslint from "typescript-eslint";

const LATIN_IDENTIFIER = "^[A-Za-z_$][A-Za-z0-9_$]*$";
const CYRILLIC = "[\\u0400-\\u04FF]";

export default defineConfig({
  files: ["eslint.config.ts", "knip.ts", ".dependency-cruiser.ts", "scripts/**/*.ts"],
  extends: [js.configs.recommended, tseslint.configs.strictTypeChecked],
  plugins: {
    sonarjs,
  },
  languageOptions: {
    parserOptions: {
      project: "tsconfig.scripts.json",
      tsconfigRootDir: import.meta.dirname,
    },
  },
  linterOptions: {
    noInlineConfig: true,
    reportUnusedDisableDirectives: "error",
  },
  rules: {
    "no-undef": "off",
    "no-unused-vars": "off",
    "no-redeclare": "off",
    eqeqeq: "error",
    "@typescript-eslint/consistent-type-imports": "error",
    "sonarjs/assertions-in-tests": "error",
    "sonarjs/no-ignored-return": "error",
    "sonarjs/anchor-precedence": "error",
    "sonarjs/duplicates-in-character-class": "error",
    "sonarjs/stateful-regex": "error",
    "sonarjs/no-inverted-boolean-check": "error",
    "@typescript-eslint/ban-ts-comment": [
      "error",
      { "ts-ignore": true, "ts-nocheck": true, "ts-expect-error": true, "ts-check": false },
    ],
    "no-warning-comments": ["error", { terms: ["prettier-ignore"], location: "anywhere" }],
    "sonarjs/comment-regex": [
      "error",
      {
        regularExpression: CYRILLIC,
        message: "Comments must be in English; Cyrillic characters are not allowed.",
      },
    ],
    "id-match": ["error", LATIN_IDENTIFIER, { onlyDeclarations: true, properties: false }],
    "@typescript-eslint/naming-convention": [
      "error",
      { selector: "function", format: ["camelCase"] },
      {
        selector: "typeLike",
        format: ["PascalCase"],
        custom: { regex: LATIN_IDENTIFIER, match: true },
      },
    ],
  },
});
