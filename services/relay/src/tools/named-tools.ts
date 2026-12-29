import document from "./named-tools.json";

export interface ArgumentSchema {
  type?: string;
  description?: string;
  enum?: string[];
  default?: unknown;
  minimum?: number;
  maximum?: number;
  minItems?: number;
  maxItems?: number;
  maxLength?: number;
  properties?: Record<string, ArgumentSchema>;
  required?: string[];
  items?: ArgumentSchema;
  additionalProperties?: boolean | ArgumentSchema;
}

export interface OptionRule {
  flag: string | null;
  unit?: string;
  prefix?: string;
  join?: string;
  labelled?: string;
  pairs?: boolean;
}

export interface CommandRun {
  kind: "command";
  command: string;
  commandFrom?: string;
  also?: string;
  fixed?: string[];
  points?: { flag: string | null; from: string[] }[];
  arguments?: Record<string, string | null | OptionRule>;
  only?: Record<string, string>;
  waits?: string;
  viewWhen?: string;
  picture?: boolean;
  isPlainText?: boolean;
  mayNeedUpdate?: boolean;
}

export type ToolRun = CommandRun | { kind: "phones" } | { kind: "batch" } | { kind: "code" | "view"; arguments: Record<string, string> };

export interface NamedTool {
  name: string;
  title: string;
  description: string;
  inputSchema: ArgumentSchema;
  annotations: { title: string; readOnlyHint: boolean; destructiveHint: boolean; openWorldHint: boolean };
  module?: string;
  run: ToolRun;
}

export const NAMED_TOOLS = document.tools as unknown as NamedTool[];

const BY_NAME = new Map(NAMED_TOOLS.map((tool) => [tool.name, tool]));

export const LISTED_TOOLS = NAMED_TOOLS.map(({ name, title, description, inputSchema, annotations }) => ({ name, title, description, inputSchema, annotations }));

export function findNamedTool(name: unknown): NamedTool | null {
  return typeof name === "string" ? BY_NAME.get(name) ?? null : null;
}
