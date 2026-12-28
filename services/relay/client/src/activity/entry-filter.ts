import type { ActivityTabRule } from "../../../src/activity/activity-tabs.ts";
import { type AgentNames, findActorName, isAgentRef } from "./agent-refs.ts";
import { findDetailText, type ReadEntry, toActionText } from "./entry-text.ts";
import { matchesRule } from "./tab-rule.ts";

export interface EntryFilter {
  rule: ActivityTabRule;
  actor: string | null;
  query: string;
}

function isFound(entry: ReadEntry, query: string, names: AgentNames): boolean {
  const words = [entry.action, toActionText(entry), findActorName(entry, names) ?? "", findDetailText(entry, names) ?? "", entry.parts.line ?? "", ...entry.parts.facts.map(({ value }) => value)];
  return words.join("\n").toLowerCase().includes(query.trim().toLowerCase());
}

export function listShownEntries(entries: readonly ReadEntry[], { rule, actor, query }: EntryFilter, names: AgentNames): ReadEntry[] {
  return entries.filter((entry) => matchesRule(entry, rule) && (actor === null || entry.connection === actor) && isFound(entry, query, names));
}

export function listEntryAgents(entries: readonly ReadEntry[]): string[] {
  return [...new Set(entries.map(({ connection }) => connection).filter(isAgentRef))];
}
