// ESLint rule: options of node:test calls are inline object literals without only, skip and todo.
import type { Rule, Scope } from "eslint";
import ts from "typescript";

type Call = Extract<Rule.Node, { type: "CallExpression" }>;
type Argument = Call["arguments"][number];
type ObjectNode = Extract<Argument, { type: "ObjectExpression" }>;
type Member = ObjectNode["properties"][number];

interface TypedServices {
  getTypeAtLocation: (node: Argument) => ts.Type;
}

const SOURCE = "node:test";
const DISABLING = ["only", "skip", "todo"];
const CALLS = new Set(["test", "it", "describe", "suite"]);
const RUNNERS = new Set(["default", "test", "it", "describe", "suite", ...DISABLING]);
const HARMLESS_TYPES = ts.TypeFlags.StringLike | ts.TypeFlags.Undefined;
const MESSAGES = {
  disabled: "Do not pass only, skip or todo options to node:test calls; keep the test running.",
  literal: "Write test options only as an inline object literal, without spread or computed keys.",
  computed: "Do not reach test, it, describe or their methods through computed access.",
  direct: "Call node:test functions directly through a static import; do not rename them by value.",
};

type Problem = keyof typeof MESSAGES;

function report(context: Rule.RuleContext, node: unknown, messageId: Problem): void {
  context.report({ node: node as Rule.Node, messageId });
}

// The written name of a property key, or undefined for a computed one.
function keyName({ key, computed }: Extract<Member, { type: "Property" }>): string | undefined {
  if (key.type === "Literal") return String(key.value);
  return key.type === "Identifier" && !computed ? key.name : undefined;
}

// Returns the problem of one property of an options literal, if it has one.
function memberProblem(member: Member): Problem | undefined {
  const name = member.type === "Property" ? keyName(member) : undefined;
  if (name === undefined) return "literal";
  return DISABLING.includes(name) ? "disabled" : undefined;
}

// Test names are strings and test bodies are functions; any other value can carry options.
function canCarryOptions(type: ts.Type): boolean {
  const parts = type.isUnion() ? type.types : [type];
  return !parts.every((part) => part.flags & HARMLESS_TYPES || part.getCallSignatures().length);
}

function checkArgument(context: Rule.RuleContext, argument: Argument): void {
  if (argument.type === "ObjectExpression") {
    argument.properties.forEach((member) => {
      const problem = memberProblem(member);
      if (problem) report(context, member, problem);
    });
    return;
  }
  const services = context.sourceCode.parserServices as TypedServices;
  const spread = argument.type === "SpreadElement";
  if (spread || canCarryOptions(services.getTypeAtLocation(argument))) {
    report(context, argument, "literal");
  }
}

// Climbs from a reference over member access, such as "test.only", and collects the names.
function memberChain(start: Rule.Node): { node: Rule.Node; names: string[] } {
  const { parent } = start;
  if (parent?.type !== "MemberExpression" || !Object.is(parent.object, start)) {
    return { node: start, names: [] };
  }
  const { property, computed } = parent;
  const name = property.type === "Identifier" && !computed ? property.name : "";
  const rest = memberChain(parent);
  const literal = property.type === "Literal" ? String(property.value) : name;
  return { node: rest.node, names: [literal, ...rest.names] };
}

// "const run = test" or "run = test" would hide later calls from this rule.
function isStored({ parent }: Rule.Node): boolean {
  if (!parent) return false;
  if (parent.type.startsWith("TS")) return isStored(parent);
  return ["VariableDeclarator", "AssignmentExpression", "Property"].includes(parent.type);
}

// The last written name of "x.test" or "test.only", with only, skip and todo dropped.
function runnerName(node: Rule.Node): { name: string; modified: boolean } {
  if (node.type === "Identifier") return { name: node.name, modified: false };
  if (node.type !== "MemberExpression" || node.property.type !== "Identifier" || node.computed) {
    return { name: "", modified: false };
  }
  if (!DISABLING.includes(node.property.name)) {
    return { name: node.property.name, modified: false };
  }
  return { name: runnerName(node.object as Rule.Node).name, modified: true };
}

interface Checker {
  checkReference: (reference: Rule.Node, path: string[]) => void;
  checkCall: (call: Call, modified: boolean) => void;
}

function createChecker(context: Rule.RuleContext): Checker {
  const checked = new Set<Call>();
  function checkCall(call: Call, modified: boolean): void {
    if (checked.has(call)) return;
    checked.add(call);
    if (modified) report(context, call, "disabled");
    call.arguments.slice(0, 2).forEach((argument) => {
      checkArgument(context, argument);
    });
  }
  // "path" is the imported name, empty for a namespace import.
  function checkReference(reference: Rule.Node, path: string[]): void {
    const { node, names } = memberChain(reference);
    const full = [...path, ...names];
    if (!full.every((name) => RUNNERS.has(name))) return;
    const { parent } = node;
    if (parent?.type === "CallExpression" && Object.is(parent.callee, node)) {
      checkCall(
        parent,
        full.some((name) => DISABLING.includes(name)),
      );
    } else if (isStored(node)) report(context, node, "direct");
  }
  return { checkReference, checkCall };
}

// "test[mode]", "x.it[0]" or x["describe"]: computed access that could pick a modifier.
function isComputedRunner(node: Rule.Node, imported: ReadonlySet<unknown>): boolean {
  if (node.type !== "MemberExpression" || !node.computed) return false;
  const { object, property } = node;
  if (property.type === "Literal" && CALLS.has(String(property.value))) return true;
  return imported.has(object) || CALLS.has(runnerName(object as Rule.Node).name);
}

type Specifier = Extract<Rule.Node, { type: "ImportDeclaration" }>["specifiers"][number];

function importedPath(specifier: Specifier): string[] {
  if (specifier.type === "ImportNamespaceSpecifier") return [];
  if (specifier.type === "ImportDefaultSpecifier") return ["default"];
  const { imported } = specifier;
  return [imported.type === "Identifier" ? imported.name : String(imported.value)];
}

function variableReferences(context: Rule.RuleContext, node: Specifier): Scope.Reference[] {
  const variables = context.sourceCode.getDeclaredVariables(node);
  return variables.flatMap((variable) => variable.references);
}

export const testOptionsRule: Rule.RuleModule = {
  meta: { type: "problem", schema: [], messages: MESSAGES },
  create(context) {
    const { checkReference, checkCall } = createChecker(context);
    const imported = new Set<unknown>();
    return {
      ImportDeclaration(node) {
        if (node.source.value !== SOURCE) return;
        node.specifiers.forEach((specifier) => {
          const path = importedPath(specifier);
          variableReferences(context, specifier).forEach(({ identifier }) => {
            if (path.every((name) => RUNNERS.has(name))) imported.add(identifier);
            checkReference(identifier as Rule.Node, path);
          });
        });
      },
      // Any "x.test(...)", "x.it(...)" or "x.describe(...)" is checked, whatever "x" is.
      CallExpression(node) {
        if (node.callee.type !== "MemberExpression") return;
        const { name, modified } = runnerName(node.callee as Rule.Node);
        if (CALLS.has(name)) checkCall(node, modified);
      },
      MemberExpression(node) {
        if (isComputedRunner(node, imported)) report(context, node, "computed");
      },
      ImportExpression(node) {
        const { source } = node;
        if (source.type === "Literal" && source.value === SOURCE) report(context, node, "direct");
      },
    };
  },
};
