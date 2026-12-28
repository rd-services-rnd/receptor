import { isJsonObject } from "../shared/logic.ts";
import type { ArgumentSchema } from "./named-tools.ts";

export function findArgumentProblem(value: unknown, schema: ArgumentSchema, name = ""): string | null {
  const label = name === "" ? "The arguments" : `\`${name}\``;
  switch (schema.type) {
    case "object": return findObjectProblem(value, schema, name, label);
    case "array": return findListProblem(value, schema, name, label);
    case "string": return findTextProblem(value, schema, label);
    case "boolean": return typeof value === "boolean" ? null : `${label} must be true or false.`;
    case "integer": return Number.isSafeInteger(value) ? findRangeProblem(value as number, schema, label) : `${label} must be a whole number.`;
    case "number": return typeof value === "number" && Number.isFinite(value) ? findRangeProblem(value, schema, label) : `${label} must be a number.`;
    default: return null;
  }
}

function findObjectProblem(value: unknown, schema: ArgumentSchema, name: string, label: string): string | null {
  if (!isJsonObject(value)) return `${label} must be an object.`;
  const missing = schema.required?.find((key) => value[key] === undefined);
  if (missing !== undefined) return `\`${missing}\` is needed.`;
  for (const [key, child] of Object.entries(value)) {
    const childSchema = Object.hasOwn(schema.properties ?? {}, key) ? schema.properties![key] : schema.additionalProperties;
    if (childSchema === false) return `\`${key}\` isn't an option here. The options are ${Object.keys(schema.properties ?? {}).join(", ")}.`;
    const problem = typeof childSchema === "object" ? findArgumentProblem(child, childSchema, name === "" ? key : `${name}.${key}`) : null;
    if (problem !== null) return problem;
  }
  return null;
}

function findListProblem(value: unknown, schema: ArgumentSchema, name: string, label: string): string | null {
  if (!Array.isArray(value)) return `${label} must be a list.`;
  if (value.length < (schema.minItems ?? 0)) return `${label} needs at least ${schema.minItems}.`;
  if (value.length > (schema.maxItems ?? Infinity)) return `${label} takes at most ${schema.maxItems}.`;
  if (schema.items === undefined) return null;
  for (const item of value) {
    const problem = findArgumentProblem(item, schema.items, name);
    if (problem !== null) return problem;
  }
  return null;
}

function findTextProblem(value: unknown, schema: ArgumentSchema, label: string): string | null {
  if (typeof value !== "string") return `${label} must be text.`;
  if (value.includes("\0")) return `${label} has a character that can't be sent.`;
  if (schema.enum !== undefined && !schema.enum.includes(value)) return `${label} must be one of ${schema.enum.join(", ")}.`;
  return value.length > (schema.maxLength ?? Infinity) ? `${label} takes at most ${schema.maxLength} characters.` : null;
}

function findRangeProblem(value: number, schema: ArgumentSchema, label: string): string | null {
  const { minimum = -Infinity, maximum = Infinity } = schema;
  return value >= minimum && value <= maximum ? null : `${label} must be from ${minimum} to ${maximum}.`;
}
