import { readFileSync } from "node:fs";
import { splitWords } from "../support/tool-samples.ts";
import type { PhoneAnswer, Row } from "./phone-file.ts";

interface KnownCommand {
  name: string;
  platforms: string[];
  flags: Record<string, boolean>;
}

const { commands } = JSON.parse(readFileSync(new URL("../../../../protocol/commands.json", import.meta.url), "utf8")) as { commands: KnownCommand[] };
const HELP = "help";

export interface PhoneCommand {
  name: string;
  args: string[];
  flags: Record<string, string | true>;
}

export type ParsedCommand = { command: PhoneCommand } | { mistake: string; name: string | null };

export function parsePhoneCommand(line: string, system: string): ParsedCommand {
  const words = splitWords(line.trim());
  if (words.shift() !== "receptor") return { mistake: "receptor: give one receptor command\n", name: null };
  if (words[0] === HELP) return { command: { name: HELP, args: words.slice(1), flags: {} } };
  const known = commands.filter(({ name, platforms }) => platforms.includes(system) && words.slice(0, name.split(" ").length).join(" ") === name)
    .sort((a, b) => b.name.length - a.name.length)[0];
  if (known === undefined) return { mistake: `receptor: unknown command '${words.join(" ")}'. Run 'receptor help'.\n`, name: null };
  return readFlags(words.slice(known.name.split(" ").length), known);
}

function readFlags(words: string[], { name, flags: known }: KnownCommand): ParsedCommand {
  const args: string[] = [];
  const flags: PhoneCommand["flags"] = {};
  const refuse = (problem: string) => ({ mistake: `receptor ${name}: ${problem}\nRun 'receptor ${name} --help'.\n`, name });
  while (words.length > 0) {
    const word = words.shift()!;
    if (word === "--") return { command: { name, args: [...args, ...words], flags } };
    if (!word.startsWith("--")) { args.push(word); continue; }
    const [key, ...value] = word.slice(2).split("=");
    if (!(key in known)) return refuse(`unknown option --${key}`);
    const given = value.length > 0 ? value.join("=") : known[key] ? words.shift() : true;
    if (given === undefined) return refuse(`option --${key} needs a value`);
    flags[key] = given;
  }
  return { command: { name, args, flags } };
}

export function findAnswer({ name, args, flags }: PhoneCommand, answers: PhoneAnswer[]): PhoneAnswer | null {
  const isFor = (answer: PhoneAnswer) => name === HELP ? args.join(" ") === (answer.args ?? []).join(" ") : (answer.args ?? []).every((word, index) => args[index] === word);
  return answers.find((answer) => answer.command === name && isFor(answer)
    && Object.entries(answer.flags ?? {}).every(([flag, wanted]) => (flag in flags) === (wanted !== null))) ?? null;
}

export function formatRows(rows: Row[], { flags }: PhoneCommand): string {
  const shown = selectFields(rows, flags.fields);
  if (flags.json) return shown.map((row) => JSON.stringify(row) + "\n").join("");
  const columns = [...new Set(shown.flatMap((row) => Object.keys(row)))];
  return [columns, ...shown.map((row) => columns.map((column) => toCell(row[column])))].map((cells) => cells.join("\t") + "\n").join("");
}

export function formatOneRow(row: Row, { flags }: PhoneCommand): string {
  const [shown] = selectFields([row], flags.fields);
  return flags.json ? JSON.stringify(shown) + "\n" : Object.entries(shown).map(([key, value]) => `${key}: ${toCell(value)}\n`).join("");
}

function selectFields(rows: Row[], given: string | true | undefined): Row[] {
  if (typeof given !== "string") return rows;
  const fields = given.split(",").map((field) => field.trim());
  return rows.map((row) => Object.fromEntries(fields.filter((field) => field in row).map((field) => [field, row[field]])));
}

function toCell(value: unknown): string {
  if (value === undefined || value === null) return "";
  return (typeof value === "object" ? JSON.stringify(value) : String(value)).replaceAll(/[\t\n]/g, " ");
}
