// ESLint rule: node:test options must not disable a test, however the options object is written.
import type { Rule, Scope } from "eslint";
import ts from "typescript";

type Expression = Extract<Rule.Node, { type: "ObjectExpression" }>;
type Member = Expression["properties"][number];
type Property = Extract<Member, { type: "Property" }>;
type Call = Extract<Rule.Node, { type: "CallExpression" }>;
type Argument = Call["arguments"][number];
type Node = Argument | Property["value"] | Member;

interface TypedServices {
  getTypeAtLocation: (node: Argument) => ts.Type;
}

type State = "off" | "on" | "unknown";
type Options = Readonly<Partial<Record<string, State>>>;

const KEYS = ["only", "skip", "todo"];
const UNSET: Options = Object.fromEntries(KEYS.map((key) => [key, "off"]));
const UNKNOWN: Options = Object.fromEntries(KEYS.map((key) => [key, "unknown"]));
const HARMLESS_TYPES = ts.TypeFlags.StringLike | ts.TypeFlags.Undefined;

// Drops "as const", "satisfies" and other TypeScript wrappers, which keep the value unchanged.
function unwrap(node: Node): Node {
  return node.type.startsWith("TS") && "expression" in node
    ? unwrap(node.expression as Node)
    : node;
}

function keyName(property: Property): string {
  const { key, computed } = property;
  if (key.type === "Literal") return String(key.value);
  return key.type === "Identifier" && !computed ? key.name : "";
}

function variableOf(context: Rule.RuleContext, node: Rule.Node): Scope.Variable | undefined {
  const scope = context.sourceCode.getScope(node);
  const reference = scope.references.find((candidate) => candidate.identifier === node);
  return reference?.resolved ?? undefined;
}

type Resolve = (node: Node) => Node | undefined;

function memberValue(owner: Node | undefined, name: string, resolve: Resolve): Node | undefined {
  if (owner?.type !== "ObjectExpression") return undefined;
  if (owner.properties.some((entry) => entry.type !== "Property")) return undefined;
  const found = (owner.properties as Property[]).findLast((entry) => keyName(entry) === name);
  return found && resolve(found.value);
}

function constValue(definition: Scope.Definition, resolve: Resolve): Node | undefined {
  const { type, parent, node, name } = definition;
  if (type !== "Variable" || parent.kind !== "const" || !node.init) return undefined;
  const value = resolve(node.init);
  if (node.id.type === "Identifier") return value;
  if (node.id.type !== "ObjectPattern") return undefined;
  const entry = node.id.properties.find((it) => it.type === "Property" && it.value === name);
  return entry?.type === "Property" ? memberValue(value, keyName(entry), resolve) : undefined;
}

// The name written by 'options.name = value' or 'options["name"] = value', else "".
function writtenName(identifier: Rule.Node): string {
  const member = identifier.parent;
  if (member?.type !== "MemberExpression") return "";
  const { parent, property, computed } = member;
  if (parent.type !== "AssignmentExpression" || parent.left !== member) return "";
  if (property.type === "Literal") return String(property.value);
  return property.type === "Identifier" && !computed ? property.name : "";
}

// After such a write to only, skip or todo, the const no longer holds what was declared.
function isRewritten({ references }: Scope.Variable): boolean {
  return references.some(({ identifier }) => KEYS.includes(writtenName(identifier as Rule.Node)));
}

function namedValue(
  context: Rule.RuleContext,
  node: Rule.Node,
  resolve: Resolve,
): Node | undefined {
  const variable = variableOf(context, node);
  const found = variable?.defs[0];
  return found && !isRewritten(variable) ? constValue(found, resolve) : undefined;
}

// Follows const names, destructuring and member access to the written value, or undefined.
function createResolver(context: Rule.RuleContext): Resolve {
  const seen = new Set<Node>();
  function follow(node: Node): Node | undefined {
    if (node.type === "Identifier") return namedValue(context, node as Rule.Node, resolve);
    if (node.type !== "MemberExpression") return node;
    const { object, property, computed } = node;
    if (computed || property.type !== "Identifier") return undefined;
    return memberValue(resolve(object as Node), property.name, resolve);
  }
  function resolve(node: Node): Node | undefined {
    const bare = unwrap(node);
    if (seen.has(bare)) return undefined;
    seen.add(bare);
    const result = follow(bare);
    seen.delete(bare);
    return result;
  }
  return resolve;
}

// The property name, or undefined for a computed key that cannot be read.
function propertyName(property: Property, resolve: Resolve): string | undefined {
  if (!property.computed || property.key.type === "Literal") return keyName(property);
  const key = resolve(property.key);
  return key?.type === "Literal" ? String(key.value) : undefined;
}

// Reads the object in source order, so a later property or spread overrides an earlier one.
function createReader(context: Rule.RuleContext): (node: Node) => Options {
  const resolve = createResolver(context);
  const open = new Set<Node>();
  function apply(options: Options, entry: Member): Options {
    return { ...options, ...(entry.type === "Property" ? own(entry) : spread(entry.argument)) };
  }
  function own(property: Property): Options {
    const name = propertyName(property, resolve);
    if (name === undefined) return UNKNOWN;
    if (!KEYS.includes(name)) return {};
    const value = resolve(property.value);
    const off = value?.type === "Literal" && value.value === false;
    return { [name]: off ? "off" : "on" };
  }
  // A spread changes only the keys that its object writes; an unreadable one may write any.
  function spread(node: Node): Options {
    const value = resolve(node);
    if (value?.type !== "ObjectExpression" || open.has(value)) return UNKNOWN;
    open.add(value);
    const written = value.properties.reduce(apply, {});
    open.delete(value);
    return written;
  }
  return (node) => {
    const value = resolve(node);
    return value?.type === "ObjectExpression" ? value.properties.reduce(apply, UNSET) : UNKNOWN;
  };
}

// Test names are strings and test bodies are functions; any other value can carry options.
function canCarryOptions(type: ts.Type): boolean {
  const parts = type.isUnion() ? type.types : [type];
  return !parts.every((part) => part.flags & HARMLESS_TYPES || part.getCallSignatures().length);
}

// A method written in a local object, such as a matcher with its own "test", is not node:test.
function isLocalMethod(context: Rule.RuleContext, { callee }: Call): boolean {
  if (callee.type !== "MemberExpression" || callee.object.type !== "Identifier") return false;
  const definition = variableOf(context, callee.object as Rule.Node)?.defs[0];
  if (definition?.type !== "Variable" || definition.parent.kind !== "const") return false;
  const { init } = definition.node;
  if (init?.type !== "ObjectExpression" || callee.property.type !== "Identifier") return false;
  const { name } = callee.property;
  return init.properties.some(
    (entry) =>
      entry.type === "Property" &&
      keyName(entry) === name &&
      entry.value.type.endsWith("FunctionExpression"),
  );
}

export function testOptionsRule(calls: string, message: string): Rule.RuleModule {
  return {
    meta: { type: "problem", schema: [], messages: { disabled: message } },
    create(context) {
      const read = createReader(context);
      const services = context.sourceCode.parserServices as TypedServices;
      function disables(argument: Argument): boolean {
        if (argument.type === "SpreadElement") return false;
        const states = Object.values(read(argument));
        if (states.includes("on")) return true;
        return states.includes("unknown") && canCarryOptions(services.getTypeAtLocation(argument));
      }
      return {
        [calls](node: Rule.Node) {
          const call = node as Call;
          if (isLocalMethod(context, call)) return;
          call.arguments
            .slice(0, 2)
            .filter(disables)
            .forEach((argument) => {
              context.report({ node: argument, messageId: "disabled" });
            });
        },
      };
    },
  };
}
