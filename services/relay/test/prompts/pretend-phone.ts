import { findAnswer, formatOneRow, formatRows, parsePhoneCommand, type PhoneCommand } from "./phone-command.ts";
import { Table, type PhoneAnswer, type PhoneFile, type RecordedAnswers, type Row } from "./phone-file.ts";
import { fillRow, fillText, listNotes, selectRows } from "./phone-rows.ts";
import { listPhotos } from "./pretend-photos.ts";
import { drawPhoto, drawSheet } from "./photo-sheet.ts";

const USAGE_EXIT = 2;
const UNAVAILABLE_EXIT = 69;
const FAILED_EXIT = 1;
const MOST_PRINTED_BYTES = 16 * 1024;
const PREVIEW_LINES = 10;
const REQUEST = "perms request";
const OUT_FOLDERS = { android: "~/.receptor/out/", ios: "out/" };

export interface PhoneCallRecord {
  line: string;
  ran: string;
  exit: number;
  output: string;
  isPlanned: boolean;
}

interface Reply {
  output: string;
  exit: number;
}

export class PretendPhone {
  readonly calls: PhoneCallRecord[] = [];
  private readonly pictures = new Map<string, () => Buffer>();
  private readonly answers: PhoneAnswer[];
  private readonly tiles: Map<string, string>;

  constructor(private readonly file: PhoneFile, { now, always, setups }: RecordedAnswers, setup = file.setup, private readonly time = file.now ?? now) {
    if (!(setup in setups)) throw new Error(`No set-up called ${setup} is recorded`);
    this.answers = [...always, ...setups[setup]];
    this.tiles = new Map(listPhotos(file, time).map(({ id, tile }) => [id, tile]));
  }

  get system(): PhoneFile["system"] {
    return this.file.system;
  }

  exec(line: string) {
    const parsed = parsePhoneCommand(line, this.file.system);
    if ("mistake" in parsed) return this.record(line, parsed.name ?? "", { output: parsed.mistake, exit: USAGE_EXIT });
    const command = this.file.system === "ios" ? placeInOut(parsed.command) : parsed.command;
    const reply = command.name === REQUEST && command.args.length > 1 ? this.requestSeveral(command) : this.answer(command);
    return this.record(line, [command.name, ...command.args].join(" "), reply ?? { output: `receptor ${command.name}: unavailable: The phone can't do that right now.\n`, exit: UNAVAILABLE_EXIT }, reply !== null);
  }

  view(path: string) {
    const draw = this.pictures.get(path);
    this.calls.push({ line: `view ${path}`, ran: "view", exit: draw === undefined ? FAILED_EXIT : 0, output: draw === undefined ? "" : "a picture", isPlanned: true });
    if (draw === undefined) return { content: [{ type: "text", text: `No file at ${path}.` }], isError: true };
    return { content: [{ type: "image", data: draw().toString("base64"), mimeType: "image/png" }], isError: false };
  }

  private answer(command: PhoneCommand): Reply | null {
    const answer = findAnswer(command, this.answers);
    if (answer === null) return null;
    if (answer.rows === undefined) return { output: answer.text ?? "", exit: answer.exit ?? 0 };
    if (answer.rows === Table.Picture) return this.savePicture(command, answer.row!);
    const shown = selectRows(answer, command, this.file, this.time);
    const { sheet } = command.flags;
    if (typeof sheet === "string" && shown.rows.length > 0) this.saveSheet(sheet, shown.rows.filter(({ number }) => number !== undefined).map(({ id }) => String(id)));
    const body = shown.rows.length > 0 ? this.print(shown.rows, command) : command.flags.json ? "" : fillText(answer.text ?? "", shown.values);
    const isNoteJson = this.file.system === "ios" && command.flags.json !== undefined;
    return { output: endLine(body) + listNotes(answer.notes ?? [], shown, this.time).map((note) => `${isNoteJson ? JSON.stringify({ note }) : note}\n`).join(""), exit: 0 };
  }

  private requestSeveral(command: PhoneCommand): Reply | null {
    const found = command.args.map((ability) => findAnswer({ ...command, args: [ability] }, this.answers));
    const refusal = found.find((answer) => answer !== null && !Array.isArray(answer.rows));
    if (refusal) return { output: refusal.text ?? "", exit: refusal.exit ?? 0 };
    if (found.includes(null)) return null;
    return { output: formatRows(found.flatMap((answer) => answer!.rows as Row[]), command), exit: 0 };
  }

  private print(rows: Row[], command: PhoneCommand): string {
    const text = formatRows(rows, command);
    if (command.flags.out === undefined && Buffer.byteLength(text) <= MOST_PRINTED_BYTES) return text;
    const path = command.flags.out ?? `${OUT_FOLDERS[this.file.system]}${command.name.replaceAll(" ", "-")}.${command.flags.json ? "jsonl" : "tsv"}`;
    const preview = text.split("\n").slice(0, PREVIEW_LINES + (command.flags.json ? 0 : 1)).join("\n");
    return `${rows.length} items (${Math.floor(Buffer.byteLength(text) / 1024)} KB) written to ${path}\n${command.flags.out === undefined ? `First lines:\n${preview}\n` : ""}`;
  }

  private savePicture(command: PhoneCommand, template: Row): Reply | null {
    if (command.args.length === 0 || command.args.some((id) => !this.tiles.has(id))) return null;
    const isSheet = "photos" in template;
    const row = fillRow(template, { id: command.args[0], photos: command.args.map((id, index) => ({ number: index + 1, id })) });
    if (typeof command.flags.out === "string") row.path = command.flags.out;
    if (isSheet) this.saveSheet(String(row.path), command.args);
    else this.pictures.set(String(row.path), () => drawPhoto(this.tiles.get(command.args[0])!));
    return { output: formatOneRow(row, command), exit: 0 };
  }

  private saveSheet(path: string, ids: string[]): void {
    this.pictures.set(path, () => drawSheet(ids.map((id) => this.tiles.get(id)!)));
  }

  private record(line: string, ran: string, { output, exit }: Reply, isPlanned = true) {
    this.calls.push({ line, ran, exit, output, isPlanned });
    return {
      content: [{ type: "text", text: `${output.trimEnd()}\n[exit ${exit}]`.trimStart() }], isError: exit !== 0,
      structuredContent: { exit_code: exit, output, truncated: false, output_path: null },
    };
  }
}

function endLine(text: string): string {
  return text === "" || text.endsWith("\n") ? text : `${text}\n`;
}

function placeInOut(command: PhoneCommand): PhoneCommand {
  const flags = Object.entries(command.flags).map(([flag, value]) => [flag, ["out", "sheet"].includes(flag) && !String(value).startsWith(OUT_FOLDERS.ios) ? OUT_FOLDERS.ios + value : value]);
  return { ...command, flags: Object.fromEntries(flags) };
}
