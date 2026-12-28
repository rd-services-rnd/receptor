import type { ActivityEntry } from "../../../src/api/owner-api.ts";
import { CODE_RUN_ACTION, MISSING_AGENT_OUTCOME, PROGRAM_EXIT_OUTCOME_PATTERN, TEXT_SENT_ACTION } from "../../../src/activity/activity-details.ts";
import {
  ACTION_LABELS, ACTION_LABELS_BY_OUTCOME, OUTCOME_LABELS, OUTCOME_PREFIX_LABELS, OUTCOME_PREFIXES_ENDING_IN_ID, OUTCOMES_STATED_BY_ACTION_LABEL, REFUSAL_REASONS, REFUSED_OUTCOME_PREFIX,
} from "../../../src/activity/activity-labels.ts";
import { toVisible } from "../controls/visible-text.ts";
import { type AgentNames, isAgentRef, toActorName } from "./agent-refs.ts";
import { type EntryDetail, parseEntryDetail } from "./entry-detail.ts";

const PROGRAM_EXIT = new RegExp(PROGRAM_EXIT_OUTCOME_PATTERN);
const FAILED = "Failed";
const PRIVATE_DETAIL = "Details stay on the phone";
const TRIED_WHEN_REFUSED: Record<string, string | undefined> = { [CODE_RUN_ACTION]: "Tried to run code", "runtime.view": "Tried to view a file" };
const TRIED_WHEN_AGENT_MISSING: Record<string, string | undefined> = {
  "remote.revoke": "Tried to disconnect an agent from the dashboard",
  "remote.pause_agent": "Tried to pause an agent from the dashboard",
};

export interface ReadEntry extends ActivityEntry {
  outcome: string;
  parts: EntryDetail;
}

function findOwn<T>(labels: Readonly<Record<string, T>>, key: string): T | null {
  return Object.hasOwn(labels, key) ? labels[key] ?? null : null;
}

export function readEntry(entry: ActivityEntry): ReadEntry {
  return { ...entry, outcome: entry.outcome ?? "", parts: parseEntryDetail(entry) };
}

export function toActionText({ action, outcome, parts }: ReadEntry): string {
  if (parts.title !== null) return toVisible(parts.title);
  const byOutcome = findOwn(findOwn(ACTION_LABELS_BY_OUTCOME, action) ?? {}, outcome);
  if (byOutcome !== null) return byOutcome;
  if (action === TEXT_SENT_ACTION && outcome !== "sent") return "Tried to send a text";
  const tried = outcome.startsWith(REFUSED_OUTCOME_PREFIX) ? findOwn(TRIED_WHEN_REFUSED, action) : outcome === MISSING_AGENT_OUTCOME ? findOwn(TRIED_WHEN_AGENT_MISSING, action) : null;
  return tried ?? findOwn(ACTION_LABELS, action) ?? "Other activity";
}

function isProgramExit({ action, outcome }: ReadEntry): boolean {
  return action === CODE_RUN_ACTION && PROGRAM_EXIT.test(outcome);
}

function findRefusalReason(outcome: string): string | null {
  return outcome.startsWith(REFUSED_OUTCOME_PREFIX) ? findOwn(REFUSAL_REASONS, outcome.slice(REFUSED_OUTCOME_PREFIX.length)) : null;
}

export function toOutcomeText(entry: ReadEntry): string {
  if (isProgramExit(entry)) return FAILED;
  const label = findOwn(OUTCOME_LABELS, entry.outcome);
  if (label !== null) return label;
  const prefix = Object.keys(OUTCOME_PREFIX_LABELS).find((start) => entry.outcome.startsWith(start));
  return prefix === undefined ? "Other result" : OUTCOME_PREFIX_LABELS[prefix] ?? "Other result";
}

export function toOutcomeSentence(entry: ReadEntry): string {
  const reason = isProgramExit(entry) ? null : findRefusalReason(entry.outcome);
  return reason === null ? toOutcomeText(entry) : `Refused because ${reason}.`;
}

export function isOutcomeShown({ action, outcome }: ReadEntry): boolean {
  return outcome !== "" && !(findOwn(OUTCOMES_STATED_BY_ACTION_LABEL, action) ?? []).includes(outcome);
}

export function isOutcomeNamed(entry: ReadEntry): boolean {
  if (isProgramExit(entry)) return false;
  const { outcome } = entry;
  return findOwn(OUTCOME_LABELS, outcome) !== null || findRefusalReason(outcome) !== null || OUTCOME_PREFIXES_ENDING_IN_ID.some((prefix) => outcome.startsWith(prefix));
}

export function isActionNamed({ action }: ReadEntry): boolean {
  return Object.hasOwn(ACTION_LABELS, action);
}

export function isPrivate({ connection, detail }: ActivityEntry): boolean {
  return connection === null && detail === null;
}

export function findDetailText(entry: ReadEntry, names: AgentNames): string | null {
  if (isPrivate(entry)) return PRIVATE_DETAIL;
  const { parts } = entry;
  if (parts.agentRef !== null) return names.has(parts.agentRef) ? toActorName(parts.agentRef, names) : null;
  const text = parts.text ?? parts.message;
  if (text === null) return null;
  return isAgentRef(text) && names.has(text) ? toActorName(text, names) : toVisible(text);
}
