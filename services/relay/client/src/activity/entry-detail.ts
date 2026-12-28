import type { ActivityEntry } from "../../../src/api/owner-api.ts";
import {
  AGENT_AND_SANDBOX_DETAIL_ACTIONS, COMMAND_ACTION, COMMAND_REFUSAL_FIELD, DETAIL_PART_SEPARATOR, MISSING_AGENT_OUTCOME, MISSING_AGENT_REF_DETAIL_ACTIONS, NAME_AND_REF_DETAIL_ACTIONS,
  PACKAGE_NAME_PATTERN, PAUSE_PLACE_DETAIL_ACTIONS, PAUSE_PLACE_PHRASE, PAUSE_PLACES_THE_ACTION_NAMES, RISK_DETAIL_ACTIONS, RISK_KEPT_ON_ENDING, TEXT_SENT_ACTION, TEXT_SENT_DETAIL_PATTERN,
} from "../../../src/activity/activity-details.ts";
import { REFUSED_RULE } from "../../../src/activity/activity-tabs.ts";
import { isJsonObject } from "../../../src/shared/json-object.ts";
import { isAgentRef } from "./agent-refs.ts";
import { matchesRule } from "./tab-rule.ts";

export interface DetailFact {
  term: string;
  value: string;
}

export interface EntryDetail {
  title: string | null;
  text: string | null;
  message: string | null;
  line: string | null;
  agentRef: string | null;
  facts: DetailFact[];
}

const NOTHING: EntryDetail = { title: null, text: null, message: null, line: null, agentRef: null, facts: [] };
const COMMAND_LINE_START = "receptor ";
const PACKAGE_IN_BRACKETS = new RegExp(` ?\\((?:${PACKAGE_NAME_PATTERN})\\)`, "g");
const BRACKETED_AT_END = / \(([^()]*)\)$/;
const TEXT_SENT_DETAIL = new RegExp(TEXT_SENT_DETAIL_PATTERN);

function parseFields(detail: string): Record<string, unknown> | null {
  if (!detail.startsWith("{")) return null;
  try {
    const value: unknown = JSON.parse(detail);
    return isJsonObject(value) ? value : null;
  } catch {
    console.warn("Activity detail unreadable");
    return null;
  }
}

function toOwnerText(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const text = value.replace(PACKAGE_IN_BRACKETS, "");
  return text.trim() === "" ? null : text;
}

function toSentence(value: unknown): string | null {
  const text = toOwnerText(value);
  return text === null ? null : text.charAt(0).toUpperCase() + text.slice(1);
}

function toCommandLine(value: unknown): string | null {
  return typeof value === "string" && value.trim() !== "" ? value : null;
}

function toCommandTitle({ done, verb }: Record<string, unknown>): string | null {
  const doneText = toOwnerText(done);
  if (doneText !== null) return doneText;
  const verbText = toOwnerText(verb);
  return verbText === null ? null : `Couldn't ${verbText}`;
}

function toPausePlace(detail: string): string | null {
  const place = toOwnerText(detail);
  return place === null || PAUSE_PLACES_THE_ACTION_NAMES.includes(place) ? null : PAUSE_PLACE_PHRASE.replace("{place}", () => place);
}

function withoutLastPart(detail: string): string {
  const at = detail.lastIndexOf(DETAIL_PART_SEPARATOR);
  return at < 0 ? detail : detail.slice(0, at);
}

function withoutBracketedRef(detail: string): string {
  return detail.replace(BRACKETED_AT_END, (bracketed: string, ref: string) => isAgentRef(ref) ? "" : bracketed);
}

function toRiskTitle(detail: string): string {
  const [title = ""] = detail.split(DETAIL_PART_SEPARATOR);
  return title.endsWith(RISK_KEPT_ON_ENDING) ? title.slice(0, -RISK_KEPT_ON_ENDING.length) : title;
}

function parseTextSent(detail: string): Pick<EntryDetail, "text" | "facts"> | null {
  const match = TEXT_SENT_DETAIL.exec(detail);
  if (match === null) return null;
  const [, name = "", number = "", message = ""] = match;
  return { text: `To ${name}`, facts: [{ term: "To", value: `${name} ${number}` }, { term: "Message", value: message }] };
}

function parseFieldsDetail(entry: ActivityEntry, fields: Record<string, unknown>): EntryDetail {
  const isCommand = entry.action === COMMAND_ACTION;
  const isRefused = matchesRule(entry, REFUSED_RULE) || typeof fields[COMMAND_REFUSAL_FIELD] === "string";
  return {
    ...NOTHING,
    title: isCommand ? toCommandTitle(fields) : null,
    text: isCommand ? null : toOwnerText(fields.done),
    message: isRefused ? toSentence(fields.msg) : null,
    line: toCommandLine(fields.line) ?? toCommandLine(fields.cmd),
  };
}

export function parseEntryDetail(entry: ActivityEntry): EntryDetail {
  const { action, detail, outcome } = entry;
  if (typeof detail !== "string") return NOTHING;
  const textSent = action === TEXT_SENT_ACTION ? parseTextSent(detail) : null;
  if (textSent !== null) return { ...NOTHING, ...textSent };
  if (outcome === MISSING_AGENT_OUTCOME && MISSING_AGENT_REF_DETAIL_ACTIONS.includes(action) && isAgentRef(detail)) return { ...NOTHING, agentRef: detail };
  if (PAUSE_PLACE_DETAIL_ACTIONS.includes(action)) return { ...NOTHING, text: toPausePlace(detail) };
  if (AGENT_AND_SANDBOX_DETAIL_ACTIONS.includes(action)) return { ...NOTHING, text: toOwnerText(withoutLastPart(detail)) };
  if (RISK_DETAIL_ACTIONS.includes(action)) return { ...NOTHING, text: toOwnerText(toRiskTitle(detail)) };
  const fields = parseFields(detail);
  if (fields !== null) return parseFieldsDetail(entry, fields);
  if (action === COMMAND_ACTION && detail.startsWith(COMMAND_LINE_START) && !detail.includes("\n")) return { ...NOTHING, line: detail };
  return { ...NOTHING, text: toOwnerText(NAME_AND_REF_DETAIL_ACTIONS.includes(action) ? withoutBracketedRef(detail) : detail) };
}
