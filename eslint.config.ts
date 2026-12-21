// ESLint for the repository: JavaScript recommended, strict and stylistic type-aware TypeScript rules, and English comments.
import js from "@eslint/js";
import type { Rule, Scope } from "eslint";
import { defineConfig } from "eslint/config";
import functional from "eslint-plugin-functional";
import security from "eslint-plugin-security";
import simpleImportSort from "eslint-plugin-simple-import-sort";
import sonarjs from "eslint-plugin-sonarjs";
import tseslint from "typescript-eslint";

const LATIN_IDENTIFIER = "^[A-Za-z_$][A-Za-z0-9_$]*$";
const CYRILLIC = "[\\u0400-\\u04FF]";
const MAX_COMPLEXITY = 5;
const MAX_PARAMS = 3;
const namedExport = { selector: "ExportDefaultDeclaration", message: "Use a named export." };
const namedColor = {
  selector:
    ":matches(FunctionDeclaration, ArrowFunctionExpression) Literal[value=/^#[0-9a-fA-F]{3,8}$/]",
  message: "Use a named constant for colors.",
};

const TEST_NAME_PATTERN = "/^(test|it|describe|suite)$/";
const TEST_MODIFIER_MESSAGE =
  "Do not use only or todo on tests; keep the test running or remove it.";
const TEST_OPTION_MESSAGE =
  "Do not pass only, skip or todo options to node:test calls; keep the test running or remove it.";
const TEST_CONDITIONAL_MESSAGE =
  "Do not register tests inside if or a ternary; use a loop or a visible t.skip() with a reason.";
const TEST_SKIP_MESSAGE =
  "Use skip only inside an if, on the test context parameter, with a non-empty string reason.";
const TEST_SKIP_CONDITION_MESSAGE =
  "Do not call skip under a constant condition such as if (true).";
const TEST_SKIP_REASON_MESSAGE = "Pass a non-empty string reason to skip.";
const TEST_OPTION_PROPERTY =
  "Property:matches([key.name=/^(only|skip|todo)$/], [key.value=/^(only|skip|todo)$/]):not([value.type='Literal'][value.value=false])";
const MEMBER_CALL = "CallExpression[callee.type='MemberExpression']";
const TEST_IDENTIFIER_CALL = `CallExpression[callee.type='Identifier'][callee.name=${TEST_NAME_PATTERN}]`;
const TEST_MEMBER_CALL = `${MEMBER_CALL}[callee.computed=false][callee.object.type='Identifier'][callee.property.name=${TEST_NAME_PATTERN}]`;
const SKIP_CALL = `${MEMBER_CALL}[callee.computed=false][callee.property.name='skip']`;
const SKIP_COMPUTED_CALL = `${MEMBER_CALL}[callee.computed=true][callee.property.value='skip']`;
const SKIP_REASON_OK =
  "[arguments.0.type='Literal'][arguments.0.raw=/^['\"]/][arguments.0.value=/\\S/]";
type CallNode = Extract<Rule.Node, { type: "CallExpression" }>;
type ObjectNode = Extract<Rule.Node, { type: "ObjectExpression" }>;
type ObjectMember = ObjectNode["properties"][number];

const DISABLING_OPTION = /^(only|skip|todo)$/;

function keyName(property: Extract<ObjectMember, { type: "Property" }>): string {
  const { key, computed } = property;
  if (key.type === "Literal") return String(key.value);
  return key.type === "Identifier" && !computed ? key.name : "";
}

function isDisablingMember(member: ObjectMember): boolean {
  if (member.type !== "Property" || !DISABLING_OPTION.test(keyName(member))) return false;
  return member.value.type !== "Literal" || member.value.value !== false;
}

function isDisablingDefinition(definition: Scope.Definition | undefined): boolean {
  if (definition?.type !== "Variable" || definition.parent.kind !== "const") return false;
  const { id, init } = definition.node;
  if (id.type !== "Identifier" || init?.type !== "ObjectExpression") return false;
  return init.properties.some(isDisablingMember);
}

// The selector below sees only inline option objects; this rule follows a name to its const object.
const testOptionsRule: Rule.RuleModule = {
  meta: { type: "problem", schema: [], messages: { disabled: TEST_OPTION_MESSAGE } },
  create(context) {
    function isDisablingArgument(argument: CallNode["arguments"][number]): boolean {
      if (argument.type !== "Identifier") return false;
      const { references } = context.sourceCode.getScope(argument);
      const reference = references.find((candidate) => candidate.identifier === argument);
      return isDisablingDefinition(reference?.resolved?.defs[0]);
    }
    return {
      [`${TEST_IDENTIFIER_CALL}, ${TEST_MEMBER_CALL}`](node: Rule.Node) {
        const call = node as CallNode;
        call.arguments
          .slice(0, 2)
          .filter(isDisablingArgument)
          .forEach((argument) => {
            context.report({ node: argument, messageId: "disabled" });
          });
      },
    };
  },
};

const testSyntaxRules = [
  {
    selector:
      `${MEMBER_CALL}[callee.computed=false][callee.object.type='Identifier']` +
      "[callee.property.name=/^(only|todo)$/]",
    message: TEST_MODIFIER_MESSAGE,
  },
  {
    selector:
      `${MEMBER_CALL}[callee.computed=true][callee.object.type='Identifier']` +
      "[callee.property.value=/^(only|todo)$/]",
    message: TEST_MODIFIER_MESSAGE,
  },
  {
    selector:
      "CallExpression:matches(" +
      `[callee.type='Identifier'][callee.name=${TEST_NAME_PATTERN}], ` +
      `${TEST_MEMBER_CALL})` +
      ":matches([arguments.0.type='ObjectExpression'], [arguments.1.type='ObjectExpression'])" +
      " > ObjectExpression > " +
      TEST_OPTION_PROPERTY,
    message: TEST_OPTION_MESSAGE,
  },
  {
    selector: `IfStatement ${TEST_IDENTIFIER_CALL}`,
    message: TEST_CONDITIONAL_MESSAGE,
  },
  {
    selector: `ConditionalExpression ${TEST_IDENTIFIER_CALL}`,
    message: TEST_CONDITIONAL_MESSAGE,
  },
  {
    selector: `IfStatement ${TEST_MEMBER_CALL}`,
    message: TEST_CONDITIONAL_MESSAGE,
  },
  {
    selector: `ConditionalExpression ${TEST_MEMBER_CALL}`,
    message: TEST_CONDITIONAL_MESSAGE,
  },
  {
    selector: `${SKIP_CALL}:not(IfStatement *)`,
    message: TEST_SKIP_MESSAGE,
  },
  {
    selector: `${SKIP_CALL}[callee.object.name=${TEST_NAME_PATTERN}]`,
    message: TEST_SKIP_MESSAGE,
  },
  {
    selector: `${SKIP_CALL}:not([callee.object.type='Identifier'])`,
    message: TEST_SKIP_MESSAGE,
  },
  {
    selector: SKIP_COMPUTED_CALL,
    message: TEST_SKIP_MESSAGE,
  },
  {
    selector: `IfStatement[test.type='Literal'] ${SKIP_CALL}`,
    message: TEST_SKIP_CONDITION_MESSAGE,
  },
  {
    selector: `${SKIP_CALL}:not(${SKIP_REASON_OK})`,
    message: TEST_SKIP_REASON_MESSAGE,
  },
];

export default defineConfig([
  {
    // Generated Vaadin frontend files are build output outside Git and are not linted.
    ignores: ["src/main/frontend/generated/**"],
  },
  {
    files: [
      "eslint.config.ts",
      "knip.ts",
      ".dependency-cruiser.ts",
      "scripts/**/*.ts",
      // Hash-pinned copies of the shared standard; they are released lint-clean under these rules.
      "standards/**/*.ts",
    ],
    extends: [
      js.configs.recommended,
      tseslint.configs.strictTypeChecked,
      tseslint.configs.stylisticTypeChecked,
    ],
    plugins: {
      functional,
      security,
      sonarjs,
      "simple-import-sort": simpleImportSort,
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
      "prefer-const": "error",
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
      "no-warning-comments": [
        "error",
        {
          terms: ["prettier-ignore", "cspell:disable", "cspell:ignore", "spell-checker:disable"],
          location: "anywhere",
        },
      ],
      "sonarjs/comment-regex": [
        "error",
        {
          regularExpression: CYRILLIC,
          message: "Comments must be in English; Cyrillic characters are not allowed.",
        },
      ],
      "functional/no-let": ["error", { allowInFunctions: true }],
      "functional/no-classes": "error",
      "functional/no-this-expressions": "error",
      "no-param-reassign": ["error", { props: true }],
      "no-continue": "error",
      "no-labels": "error",
      "sonarjs/cognitive-complexity": ["error", MAX_COMPLEXITY],
      "max-lines-per-function": ["error", { max: 30 }],
      "max-depth": ["error", 2],
      "max-params": ["error", MAX_PARAMS],
      "no-nested-ternary": "error",
      "@typescript-eslint/explicit-module-boundary-types": "error",
      "@typescript-eslint/switch-exhaustiveness-check": "error",
      "@typescript-eslint/naming-convention": [
        "error",
        { selector: "function", format: ["camelCase"] },
        {
          selector: "typeLike",
          format: ["PascalCase"],
          custom: { regex: LATIN_IDENTIFIER, match: true },
        },
      ],
      "id-match": ["error", LATIN_IDENTIFIER, { onlyDeclarations: true, properties: false }],
      "security/detect-bidi-characters": "error",
      "security/detect-child-process": "error",
      "security/detect-eval-with-expression": "error",
      "security/detect-pseudoRandomBytes": "error",
      "simple-import-sort/imports": "error",
      "simple-import-sort/exports": "error",
      "no-restricted-syntax": ["error", namedExport, namedColor],
    },
  },
  {
    files: ["eslint.config.ts", "knip.ts", ".dependency-cruiser.ts"],
    rules: {
      "no-restricted-syntax": ["error", namedColor],
    },
  },
  {
    files: ["scripts/**/*.ts"],
    ignores: ["scripts/**/*.test.ts"],
    rules: {
      "@typescript-eslint/no-magic-numbers": [
        "error",
        {
          ignore: [-1, 0, 1, 2],
          ignoreArrayIndexes: true,
        },
      ],
      "sonarjs/no-duplicate-string": ["error", { threshold: 3 }],
    },
  },
  {
    files: ["scripts/**/*.test.ts"],
    plugins: { local: { rules: { "test-options": testOptionsRule } } },
    rules: {
      "local/test-options": "error",
      "sonarjs/no-exclusive-tests": "error",
      "sonarjs/no-skipped-tests": "error",
      "sonarjs/no-duplicate-test-title": "error",
      "sonarjs/no-empty-test-title": "error",
      "sonarjs/no-trivial-assertions": "error",
      "sonarjs/inverted-assertion-arguments": "error",
      "sonarjs/no-incomplete-assertions": "error",
      "sonarjs/assertions-in-test-cases": "error",
      "sonarjs/async-test-assertions": "error",
      "sonarjs/no-incompatible-assertion-types": "error",
      "sonarjs/hooks-before-test-cases": "error",
      "no-restricted-syntax": ["error", namedExport, namedColor, ...testSyntaxRules],
    },
  },
]);
