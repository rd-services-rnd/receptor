import { readFileSync } from "node:fs";

export type Row = Record<string, unknown>;

export enum NoteWhen {
  Some = "some",
  None = "none",
  More = "more",
  PastSheet = "past_sheet",
  Today = "today",
  UnknownDays = "unknown_days",
  FewDays = "few_days",
  LateStart = "late_start",
  WholeRecord = "whole_record",
}

export type PhoneNote = string | { when: NoteWhen; text: string };

export enum Table {
  Photos = "photos",
  Picture = "picture",
  Steps = "steps",
  Events = "events",
  AppMinutes = "app_minutes",
  UsageDays = "usage_days",
}

export interface PhoneAnswer {
  command: string;
  args?: string[];
  flags?: Record<string, true | null>;
  text?: string;
  exit?: number;
  rows?: Row[] | Table;
  row?: Row;
  limit?: number;
  since?: string;
  until?: string;
  notes?: PhoneNote[];
}

export interface RecordedAnswers {
  now: string;
  always: PhoneAnswer[];
  setups: Record<string, PhoneAnswer[]>;
}

export interface PhoneFile {
  system: "android" | "ios";
  about: string;
  now?: string;
  setup: string;
  searched?: number;
  photos?: { count: number; pets: Record<string, string> };
  steps?: Record<string, number | null>;
  events?: Row[];
  usage_days?: Row[];
  app_minutes?: Record<string, Record<string, number>>;
}

export function readPhoneFile(name: string): PhoneFile {
  return readJson(`phones/${name}.json`) as PhoneFile;
}

export function readRecordedAnswers(system: string): RecordedAnswers {
  return readJson(`recorded/${system}.json`) as RecordedAnswers;
}

function readJson(path: string): unknown {
  return JSON.parse(readFileSync(new URL(path, import.meta.url), "utf8"));
}
