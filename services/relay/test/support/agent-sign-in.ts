import type { AgentSetDO } from "../../src/sets/agent-set.ts";
import type { PhoneIssue } from "../../src/sets/set-members.ts";
import type { Profile } from "../../src/sets/set-sign-ins.ts";

export const env = {
  PHONE: { idFromName: (id: string) => id, get: () => ({ queueEnding: () => true }) },
  OWNER: { idFromName: (id: string) => id, get: () => ({ deleteAgentSet: () => {} }) },
};

type AgentSet = InstanceType<typeof AgentSetDO>;

export function buildProfile(letter: string): Profile {
  return { generation: "generation-" + letter, publicKey: letter.repeat(87), locked: "locked-" + letter, client: "client-" + letter };
}

export function buildIssue(sealed: string, expiresAtMs: number, signInIds: string[]): PhoneIssue {
  return { expiresAtMs, seals: Object.fromEntries(signInIds.map((id) => [id, { sealed: sealed + id.slice(0, 1) }])) };
}

export function checkoutPhone(set: AgentSet, account: string, phoneId: string) {
  const generation = set.findProfile(account)?.generation;
  return (generation && set.checkoutForGrant(phoneId, account, generation)) || { kind: "signed_out" as const };
}
