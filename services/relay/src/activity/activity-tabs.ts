import { REFUSED_OUTCOME_PREFIX } from "./activity-labels.ts";

export const EXIT_DENIED = 77;

export type ActivityTabRule =
  | { kind: "every" }
  | { kind: "match"; actions: readonly string[]; outcomes: readonly string[]; outcomePrefixes: readonly string[] };

export interface ActivityTab {
  key: string;
  label: string;
  rule: ActivityTabRule;
}

export const REFUSED_RULE: ActivityTabRule = {
  kind: "match", actions: ["sms.refused", "net.blocked"], outcomes: [`exit ${EXIT_DENIED}`], outcomePrefixes: [REFUSED_OUTCOME_PREFIX],
};

export const ACTIVITY_TABS: readonly ActivityTab[] = [
  { key: "all", label: "All", rule: { kind: "every" } },
  { key: "refused", label: "Refused", rule: REFUSED_RULE },
  { key: "asked", label: "Asked you", rule: { kind: "match", actions: ["confirm", "unlock.asked"], outcomes: [], outcomePrefixes: [] } },
  { key: "sent", label: "Sent or called", rule: { kind: "match", actions: ["sms.send", "call.dial", "notif.reply"], outcomes: [], outcomePrefixes: [] } },
  {
    key: "settings",
    label: "Setting changes",
    rule: {
      kind: "match",
      actions: [
        "mode.set", "risk.on", "risk.off", "asking.on", "asking.off", "app.allow", "app.access", "app.remove", "denylist.add", "denylist.remove",
        "ability.on", "ability.off", "allowlist.add", "allowlist.remove", "connection.rename", "sandbox.limit",
        "site.allow", "site.remove", "site.block", "site.unblock", "photos.search_on", "photos.search_off",
      ],
      outcomes: [],
      outcomePrefixes: [],
    },
  },
];
