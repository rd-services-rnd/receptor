import type { ArgumentSchema, NamedTool } from "../../src/tools/named-tools.ts";

export function sampleArguments(tool: NamedTool): Record<string, unknown> {
  return Object.fromEntries(Object.entries(tool.inputSchema.properties ?? {}).map(([name, schema]) => [name, sampleValue(name, schema)]));
}

function sampleValue(name: string, schema: ArgumentSchema): unknown {
  if (name === "phone") return "tablet";
  if (schema.enum) return schema.enum[0];
  switch (schema.type) {
    case "boolean": return true;
    case "integer":
    case "number": return schema.default ?? schema.minimum ?? 1;
    case "array": return [sampleValue("", schema.items!), sampleValue("", schema.items!)];
    case "object": return schema.properties ? Object.fromEntries(Object.entries(schema.properties).map(([key, child]) => [key, sampleValue(key, child)])) : { key: "it's" };
    default: return `--it's "$(x)" ${name}`;
  }
}

export function splitWords(line: string): string[] {
  return line.match(/(?:'[^']*'|"[^"]*"|[^\s'"])+/g)!.map((word) => word.replace(/'([^']*)'|"([^"]*)"/g, (_, single, double) => single ?? double));
}
