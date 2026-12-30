import { listPhotos } from "./pretend-photos.ts";
import type { PhoneCommand } from "./phone-command.ts";
import { NoteWhen, Table, type PhoneAnswer, type PhoneFile, type PhoneNote, type Row } from "./phone-file.ts";

const DAY_MS = 86_400_000;
const UNIT_MS: Record<string, number> = { m: 60_000, h: 3_600_000, d: DAY_MS };
const ENOUGH_DAYS = 3;
const MOST_ON_A_SHEET = 48;
const STEP_SOURCE = "com.example.stridewell";
const SUBJECT_TILES: Record<string, string[]> = { cat: ["cat"], dog: ["dog"], pet: ["cat", "dog"] };

export interface ShownRows {
  rows: Row[];
  hasMore: boolean;
  values: Record<string, unknown>;
}

interface Range {
  since: string | null;
  until: string | null;
}

export function selectRows(answer: PhoneAnswer, { flags }: PhoneCommand, file: PhoneFile, now: string): ShownRows {
  if (Array.isArray(answer.rows)) return { rows: answer.rows, hasMore: false, values: {} };
  const range = answer.rows === Table.Events ? readComing(answer, flags, now) : readPast(answer, flags, now);
  const all = listRows(answer.rows!, file, range, flags.subject, now);
  const limit = typeof flags.limit === "string" ? Number(flags.limit) : answer.limit ?? null;
  const chosen = limit === null ? all : all.slice(0, limit);
  const rows = chosen.map((values, index) => answer.row === undefined ? values : fillRow(answer.row, { ...values, number: flags.sheet && index < MOST_ON_A_SHEET ? index + 1 : undefined }));
  return {
    rows, hasMore: answer.limit !== undefined && all.length > chosen.length,
    values: {
      limit, since: range.since, until: range.until ?? now.slice(0, "2026-01-01".length), first: all[0]?.day, path: flags.sheet,
      searched: file.searched, total: file.photos?.count,
    },
  };
}

function readPast({ rows, since, until }: PhoneAnswer, flags: PhoneCommand["flags"], now: string): Range {
  const byDay = rows !== Table.Photos;
  const days = typeof flags.days === "string" ? `${Number(flags.days) - 1 + Number.parseInt(until ?? "0")}d` : undefined;
  return { since: readTime(flags.since ?? days ?? since, now, -1, byDay), until: readTime(flags.until ?? until, now, -1, byDay) };
}

function readComing({ since, until }: PhoneAnswer, flags: PhoneCommand["flags"], now: string): Range {
  const from = readTime(flags.from ?? since, now, 1);
  return { since: from, until: flags.to === undefined ? readTime(until, from ?? now, 1) : readTime(flags.to, now, 1) };
}

function listRows(table: Table, file: PhoneFile, { since, until }: Range, subject: string | true | undefined, now: string): Row[] {
  const isInRange = (at: string) => (since === null || at >= since) && (until === null || at <= until);
  switch (table) {
    case Table.Photos: {
      const newest = listPhotos(file, now);
      const searched = typeof subject === "string" ? newest.slice(0, file.searched) : newest;
      return searched.map(({ id, time, tile }) => ({ id, time, label: findLabel(tile, subject) }))
        .filter(({ time, label }) => isInRange(time) && (subject === undefined || label !== null));
    }
    case Table.Steps: {
      const days = Object.entries(file.steps ?? {}).filter(([day]) => isInRange(day)).sort(([a], [b]) => a.localeCompare(b));
      return days.some(([, value]) => value !== null) ? days.map(([date, value]) => ({ date, value, sources: value === null ? [] : [STEP_SOURCE] })) : [];
    }
    case Table.Events: {
      const coming = (file.events ?? []).filter((event) => (since === null || String(event.end) > since) && (until === null || String(event.start) < until));
      return coming.sort((a, b) => String(a.start).localeCompare(String(b.start))).map((event) => ({ ...event, id: `event-${file.events!.indexOf(event) + 1}` }));
    }
    case Table.UsageDays: return (file.usage_days ?? []).filter(({ day }) => isInRange(String(day)));
    case Table.AppMinutes: return sumMinutes(file.app_minutes ?? {}, isInRange, now);
    case Table.Picture: throw new Error("A picture has no rows");
  }
}

function sumMinutes(minutes: Record<string, Record<string, number>>, isInRange: (day: string) => boolean, now: string): Row[] {
  const totals = new Map<string, { minutes: number; last: string }>();
  for (const [day, apps] of Object.entries(minutes).filter(([day]) => isInRange(day)).sort(([a], [b]) => a.localeCompare(b))) {
    for (const [app, used] of Object.entries(apps)) totals.set(app, { minutes: (totals.get(app)?.minutes ?? 0) + used, last: day });
  }
  return [...totals].sort(([, a], [, b]) => b.minutes - a.minutes).map(([app, total]) => ({
    app, package: `com.example.${app.toLowerCase().replaceAll(/[^a-z]/g, "")}`, minutes: total.minutes,
    last_used: now.startsWith(total.last) ? now : `${total.last}T21:40:00Z`,
  }));
}

function findLabel(tile: string, subject: string | true | undefined): string | null {
  if (typeof subject !== "string") return null;
  const kinds = SUBJECT_TILES[subject.toLowerCase()] ?? [];
  return kinds.includes(tile.replace(/-\d+$/, "")) ? subject[0].toUpperCase() + subject.slice(1).toLowerCase() : null;
}

export function fillRow(row: Row, values: Record<string, unknown>): Row {
  return Object.fromEntries(Object.entries(row).map(([key, value]) => [key, fill(value, values)]).filter(([, value]) => value !== undefined));
}

function fill(value: unknown, values: Record<string, unknown>): unknown {
  if (Array.isArray(value)) return value.map((item) => fill(item, values));
  if (typeof value !== "string") return value;
  const whole = /^\{(\w+)\}$/.exec(value);
  return whole === null ? fillText(value, values) : values[whole[1]];
}

export function fillText(text: string, values: Record<string, unknown>): string {
  return text.replaceAll(/\{(\w+)\}/g, (_, name: string) => String(values[name] ?? ""));
}

export function listNotes(notes: PhoneNote[], shown: ShownRows, now: string): string[] {
  return notes.filter((note) => typeof note === "string" || isShown(note.when, shown, now)).map((note) => fillText(typeof note === "string" ? note : note.text, shown.values));
}

function isShown(when: NoteWhen, { rows, hasMore, values }: ShownRows, now: string): boolean {
  const isToday = ({ date }: Row) => now.startsWith(String(date));
  const isLate = String(values.first) > String(values.since);
  switch (when) {
    case NoteWhen.Some: return rows.length > 0;
    case NoteWhen.None: return rows.length === 0;
    case NoteWhen.More: return hasMore;
    case NoteWhen.PastSheet: return rows.length > MOST_ON_A_SHEET || hasMore && rows.length === MOST_ON_A_SHEET;
    case NoteWhen.Today: return rows.some(isToday);
    case NoteWhen.UnknownDays: return rows.some(({ value }) => value === null);
    case NoteWhen.FewDays: return rows.length > 0 && rows.filter((row) => row.value !== null && !isToday(row)).length < ENOUGH_DAYS;
    case NoteWhen.LateStart: return rows.length > 0 && isLate;
    case NoteWhen.WholeRecord: return rows.length > 0 && !isLate;
  }
}

function readTime(value: string | true | undefined, now: string, direction: 1 | -1, byDay = false): string | null {
  if (typeof value !== "string") return null;
  const length = /^(\d+)([mhd])$/.exec(value);
  const text = length === null ? value === "now" ? now : value : new Date(Date.parse(toUtc(now)) + direction * Number(length[1]) * UNIT_MS[length[2]]).toISOString();
  return byDay ? text.slice(0, "2026-01-01".length) : text;
}

function toUtc(time: string): string {
  return /T[\d:.]+$/.test(time) ? `${time}Z` : time;
}
