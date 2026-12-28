import type { ActivityEntry } from "../../../src/api/owner-api.ts";
import type { ActivityTabRule } from "../../../src/activity/activity-tabs.ts";

export function matchesRule({ action, outcome }: Pick<ActivityEntry, "action" | "outcome">, rule: ActivityTabRule): boolean {
  if (rule.kind === "every" || rule.actions.includes(action)) return true;
  return typeof outcome === "string" && (rule.outcomes.includes(outcome) || rule.outcomePrefixes.some((prefix) => outcome.startsWith(prefix)));
}
