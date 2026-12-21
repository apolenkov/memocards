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
const RUNNERS = new Set(["default", "test", "it", "describe", "suite", ...DISABLING]);
const HARMLESS_TYPES = ts.TypeFlags.StringLike | ts.TypeFlags.Undefined;
const MESSAGES = {
  disabled: "Do not pass only, skip or todo options to node:test calls; keep the test running.",
  literal: "Write test options only as an inline object literal, without spread or computed keys.",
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
  if (parent?.type !== "MemberExpression" || parent.object !== start) {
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

function inlineBodies({ arguments: list }: Call): Rule.Node[] {
  const bodies = list.filter((argument) => argument.type.endsWith("FunctionExpression"));
  return bodies as Rule.Node[];
}

// The first parameter of an inline test body is the test context; "t.test" is node:test too.
function checkContext(
  context: Rule.RuleContext,
  body: Rule.Node,
  checkCall: (call: Call) => void,
): void {
  const [first] = (body as Extract<Rule.Node, { type: "ArrowFunctionExpression" }>).params;
  if (first?.type !== "Identifier") return;
  const variables = context.sourceCode.getDeclaredVariables(body);
  const parameter = variables.find((variable) => variable.name === first.name);
  parameter?.references.forEach(({ identifier }) => {
    const { node, names } = memberChain(identifier as Rule.Node);
    const { parent } = node;
    if (names[0] === "test" && parent?.type === "CallExpression") checkCall(parent);
  });
}

function createChecker(context: Rule.RuleContext): (reference: Rule.Node, path: string[]) => void {
  function checkCall(call: Call): void {
    call.arguments.slice(0, 2).forEach((argument) => {
      checkArgument(context, argument);
    });
    inlineBodies(call).forEach((body) => {
      checkContext(context, body, checkCall);
    });
  }
  // "path" is the imported name, empty for a namespace import.
  return (reference, path) => {
    const { node, names } = memberChain(reference);
    const full = [...path, ...names];
    if (!full.every((name) => RUNNERS.has(name))) return;
    const { parent } = node;
    if (parent?.type !== "CallExpression" || parent.callee !== node) {
      if (isStored(node)) report(context, node, "direct");
      return;
    }
    if (full.some((name) => DISABLING.includes(name))) report(context, node, "disabled");
    checkCall(parent);
  };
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
    const check = createChecker(context);
    return {
      ImportDeclaration(node) {
        if (node.source.value !== SOURCE) return;
        node.specifiers.forEach((specifier) => {
          variableReferences(context, specifier).forEach(({ identifier }) => {
            check(identifier as Rule.Node, importedPath(specifier));
          });
        });
      },
      ImportExpression(node) {
        const { source } = node;
        if (source.type === "Literal" && source.value === SOURCE) report(context, node, "direct");
      },
    };
  },
};
