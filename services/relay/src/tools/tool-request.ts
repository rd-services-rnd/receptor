import { findArgumentProblem } from "./argument-check.ts";
import { buildCommandWords, toCommandLine, type ToolArguments } from "./command-words.ts";
import { type CommandRun, findNamedTool, type NamedTool } from "./named-tools.ts";

export type PhoneToolCall = { name: "exec" | "view"; arguments: ToolArguments };

export type ToolRequest =
  | { kind: "phones" }
  | { kind: "call"; call: PhoneToolCall; picture: { maxPixels: number | undefined } | null }
  | { kind: "refused"; text: string };

const PHONE = "phone";
const BATCH = "batch";
const STEPS_END = "EOF";
const WAIT_MARGIN_SECONDS = 30;
const LONGEST_CALL_SECONDS = 3600;

export function needsPhone(tool: NamedTool): boolean {
  return tool.run.kind !== "phones";
}

export function buildToolRequest(tool: NamedTool, args: ToolArguments, platform: string | null): ToolRequest {
  const problem = findArgumentProblem(args, tool.inputSchema);
  if (problem !== null) return refuse(problem);
  const { run } = tool;
  switch (run.kind) {
    case "phones": return { kind: "phones" };
    case "batch": return buildBatch(args, platform);
    case "code": return toCall("exec", rename(args, run.arguments));
    case "view": return toCall("view", rename(args, run.arguments));
    case "command": return buildCommand(tool, run, args, platform);
  }
}

function buildCommand(tool: NamedTool, run: CommandRun, args: ToolArguments, platform: string | null): ToolRequest {
  if (run.viewWhen !== undefined && args[run.viewWhen] !== undefined) return toCall("view", withoutPhone(args));
  if (run.also !== undefined) return toCall("exec", { cmd: toBatchLine([run.command.split(" "), run.also.split(" ")], ["--keep-going"]) });
  const cmd = toCommandLine(buildCommandWords(run, args, platform));
  const waited = run.waits === undefined ? undefined : args[run.waits] ?? tool.inputSchema.properties?.[run.waits].default;
  const limit = typeof waited === "number" ? { timeout_s: Math.min(waited + WAIT_MARGIN_SECONDS, LONGEST_CALL_SECONDS) } : {};
  const picture = run.picture ? { maxPixels: args.max_size as number | undefined ?? tool.inputSchema.properties?.max_size?.default as number | undefined } : null;
  return { kind: "call", call: { name: "exec", arguments: { cmd, ...limit } }, picture };
}

function buildBatch(args: ToolArguments, platform: string | null): ToolRequest {
  const steps: string[][] = [];
  for (const [index, action] of (args.actions as { tool: string; arguments: ToolArguments }[]).entries()) {
    const refuseStep = (text: string) => refuse(`Action ${index + 1}: ${text}`);
    const tool = findNamedTool(action.tool);
    if (tool === null) return refuseStep(`there is no tool called ${action.tool}.`);
    const { run } = tool;
    if (run.kind !== "command" || run.picture || run.also !== undefined || (run.viewWhen !== undefined && action.arguments[run.viewWhen] !== undefined)) {
      return refuseStep(`${action.tool} can't be part of a batch. Use it on its own.`);
    }
    const problem = findArgumentProblem({ ...action.arguments, [PHONE]: args[PHONE] }, tool.inputSchema);
    if (problem !== null) return refuseStep(problem);
    const words = buildCommandWords(run, action.arguments, platform);
    if (words.some((word) => /[\r\n]/.test(word))) return refuseStep("text with a line break can't be part of a batch. Use the tool on its own.");
    steps.push(words);
  }
  const options = [...(args.keep_going === true ? ["--keep-going"] : []), ...(typeof args.reason === "string" ? [`--why=${args.reason}`] : [])];
  return toCall("exec", { cmd: toBatchLine(steps, options) });
}

function toBatchLine(steps: string[][], options: string[]): string {
  return `${toCommandLine([BATCH, ...options, "--json"])} <<'${STEPS_END}'\n${steps.map(toCommandLine).join("\n")}\n${STEPS_END}`;
}

function rename(args: ToolArguments, names: Record<string, string>): ToolArguments {
  return Object.fromEntries(Object.entries(names).filter(([name]) => args[name] !== undefined).map(([name, phoneName]) => [phoneName, args[name]]));
}

function withoutPhone({ [PHONE]: _, ...rest }: ToolArguments): ToolArguments {
  return rest;
}

function toCall(name: PhoneToolCall["name"], args: ToolArguments): ToolRequest {
  return { kind: "call", call: { name, arguments: args }, picture: null };
}

function refuse(text: string): ToolRequest {
  return { kind: "refused", text };
}
