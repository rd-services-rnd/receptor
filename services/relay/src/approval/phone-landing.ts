import type { Env } from "../env.ts";
import { toPhoneName } from "../owner/owner-devices.ts";
import type { NamedPhone, Recipient } from "../sets/set-joins.ts";
import type { PhoneIssue } from "../sets/set-members.ts";
import { type PhoneAddress, redeemPhone, sealForSignIns } from "../sets/set-phone.ts";
import type { AgentRequest } from "./authorize-query.ts";

type Reply<T> = T | Promise<T>;

export interface LandingSet {
  claimAnswer(nonce: string): Reply<boolean>;
  releaseAnswer(nonce: string): Reply<void>;
  dropQuestion(nonce: string): Reply<void>;
  listRecipients(phoneId: string, joiningId: string | null): Reply<Recipient[]>;
  land(account: string, joiningId: string, nonce: string, phone: NamedPhone, issue: PhoneIssue): Reply<boolean>;
  signOutAbandoned(phoneId: string, ref: string | undefined): Reply<void>;
}

export interface ApprovedAnswer extends PhoneAddress {
  nonce: string;
  verifier: string;
  joining: string;
  code: string;
  agent: AgentRequest;
}

export type Landing = "landed" | "claimed" | "not_sent" | "refused" | "abandoned";

export function buildCodeFields(code: string, verifier: string, { redirect }: AgentRequest): Record<string, string> {
  return { grant_type: "authorization_code", code, code_verifier: verifier, redirect_uri: redirect };
}

export async function landPhone(env: Env, set: LandingSet, answer: ApprovedAnswer): Promise<Landing> {
  const { account, phoneId, nonce, verifier, joining, code, agent } = answer;
  if (!await set.claimAnswer(nonce)) return "claimed";
  const issued = await redeemPhone(env, answer, agent.clientId, buildCodeFields(code, verifier, agent));
  if (issued === "not_sent") {
    await set.releaseAnswer(nonce);
    return "not_sent";
  }
  if (issued === "signed_out") {
    await set.dropQuestion(nonce);
    return "refused";
  }
  const name = await findLinkedName(env, account, phoneId);
  if (name === null) {
    await set.dropQuestion(nonce);
    await set.signOutAbandoned(phoneId, issued.connectionRef);
    return "refused";
  }
  const issue = await sealForSignIns(answer, issued, await set.listRecipients(phoneId, joining), null);
  return await set.land(account, joining, nonce, { phoneId, name }, issue) ? "landed" : "abandoned";
}

async function findLinkedName(env: Env, account: string, phoneId: string): Promise<string | null> {
  const status = await env.PHONE.get(env.PHONE.idFromName(phoneId)).findPhoneStatus(account, true);
  const isLinked = (await env.OWNER.get(env.OWNER.idFromName(account)).listPhones()).includes(phoneId);
  return status !== null && isLinked ? toPhoneName(phoneId, status.deviceName) : null;
}
