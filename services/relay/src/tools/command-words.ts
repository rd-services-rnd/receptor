import type { CommandRun, OptionRule } from "./named-tools.ts";

export type ToolArguments = Record<string, unknown>;

const PROGRAM = "receptor";
const END_OF_OPTIONS = "--";

export function quoteWord(word: string): string {
  return `'${word.replaceAll("'", `'"'"'`)}'`;
}

export function toCommandLine(words: string[]): string {
  return [PROGRAM, ...words.map(quoteWord)].join(" ");
}

export function buildCommandWords(run: CommandRun, args: ToolArguments, platform: string | null): string[] {
  const options: string[] = [...(run.fixed ?? [])];
  const positionals: string[] = [];
  const put = (flag: string | null, text: string) => flag === null ? positionals.push(text) : options.push(`--${flag}=${text}`);
  for (const [name, rule] of Object.entries(run.arguments ?? {})) {
    const value = args[name];
    if (value === undefined || isForAnotherPlatform(run, name, platform)) continue;
    const option = typeof rule === "object" && rule !== null ? rule : { flag: rule };
    if (typeof value === "boolean") {
      if (value) options.push(`--${option.flag}`);
      continue;
    }
    for (const text of listTexts(value, option)) put(option.flag, text);
  }
  for (const { flag, from } of run.points ?? []) {
    if (from.every((name) => args[name] !== undefined)) put(flag, from.map((name) => args[name]).join(","));
  }
  const command = run.commandFrom === undefined ? run.command : `${run.command} ${args[run.commandFrom]}`;
  const shape = run.isPlainText ? [] : ["--json"];
  return [...command.split(" "), ...options, ...shape, ...(positionals.length === 0 ? [] : [END_OF_OPTIONS, ...positionals])];
}

function isForAnotherPlatform(run: CommandRun, name: string, platform: string | null): boolean {
  const only = run.only?.[name];
  return only !== undefined && only !== platform;
}

function listTexts(value: unknown, rule: OptionRule): string[] {
  if (rule.pairs) return Object.entries(value as Record<string, string>).map(([key, text]) => `${key}=${text}`);
  const items = Array.isArray(value) ? value : [value];
  if (rule.join !== undefined) return items.length === 0 ? [] : [items.join(rule.join)];
  return items.map((item) => (rule.prefix ?? "") + toText(item, rule) + (rule.unit ?? ""));
}

function toText(item: unknown, { labelled }: OptionRule): string {
  if (labelled === undefined) return String(item);
  const entry = item as Record<string, string | undefined>;
  return entry.label === undefined ? entry[labelled]! : `${entry.label}:${entry[labelled]}`;
}
