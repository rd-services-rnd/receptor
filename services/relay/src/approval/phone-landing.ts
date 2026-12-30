import type { Env } from "../env.ts";
import { toPhoneName } from "../owner/owner-devices.ts";
import type { NamedPhone, Recipient } from "../sets/set-joins.ts";
import type { PhoneIssue } from "../sets/set-members.ts";
import { type IssuedTokens, type PhoneAddress, redeemPhone, sealForSignIns } from "../sets/set-phone.ts";
import type { AgentRequest } from "./authorize-query.ts";

type Reply<T> = T | Promise<T>;

export interface RedeemingSet {
  claimAnswer(nonce: string): Reply<boolean>;
  releaseAnswer(nonce: string): Reply<void>;
  dropQuestion(nonce: string): Reply<void>;
  listRecipients(phoneId: string, joiningId: string | null): Reply<Recipient[]>;
  listAdditionRecipients(phoneId: string): Reply<Recipient[]>;
  signOutAbandoned(phoneId: string, ref: string | undefined): Reply<void>;
}

export interface LandingSet extends RedeemingSet {
  land(account: string, joiningId: string, nonce: string, phone: NamedPhone, issue: PhoneIssue): Reply<boolean>;
}

export interface ApprovedAnswer extends PhoneAddress {
  nonce: string;
  verifier: string;
  joining: string | null;
  code: string;
  agent: AgentRequest;
}

export interface RedeemedPhone {
  phone: NamedPhone;
  issue: PhoneIssue;
}

export type Landing = "landed" | "claimed" | "not_sent" | "refused" | "abandoned";

export function buildCodeFields(code: string, verifier: string, { redirect }: AgentRequest): Record<string, string> {
  return { grant_type: "authorization_code", code, code_verifier: verifier, redirect_uri: redirect };
}

export async function landPhone(env: Env, set: LandingSet, answer: ApprovedAnswer & { joining: string }): Promise<Landing> {
  const { account, nonce, joining } = answer;
  if (!await set.claimAnswer(nonce)) return "claimed";
  return redeemClaimedAnswer(env, set, answer, async ({ phone, issue }) => await set.land(account, joining, nonce, phone, issue) ? "landed" : "abandoned");
}

export async function redeemClaimedAnswer<T>(env: Env, set: RedeemingSet, answer: ApprovedAnswer, save: (redeemed: RedeemedPhone) => Promise<T>): Promise<T | "not_sent" | "refused"> {
  const { nonce, verifier, code, agent } = answer;
  const issued = await redeemPhone(env, answer, agent.clientId, buildCodeFields(code, verifier, agent));
  if (issued === "not_sent") {
    await set.releaseAnswer(nonce);
    return "not_sent";
  }
  if (issued === "signed_out") {
    await set.dropQuestion(nonce);
    return "refused";
  }
  try {
    const redeemed = await sealRedeemed(env, set, answer, issued);
    if (redeemed !== null) return await save(redeemed);
  } catch (error) {
    await endUnsaved(set, answer, issued);
    throw error;
  }
  await endUnsaved(set, answer, issued);
  return "refused";
}

async function endUnsaved(set: RedeemingSet, { nonce, phoneId }: ApprovedAnswer, { connectionRef }: IssuedTokens): Promise<void> {
  await set.dropQuestion(nonce);
  await set.signOutAbandoned(phoneId, connectionRef);
}

async function sealRedeemed(env: Env, set: RedeemingSet, answer: ApprovedAnswer, issued: IssuedTokens): Promise<RedeemedPhone | null> {
  const { account, phoneId, joining } = answer;
  const name = await findLinkedName(env, account, phoneId);
  if (name === null) return null;
  const recipients = joining === null ? await set.listAdditionRecipients(phoneId) : await set.listRecipients(phoneId, joining);
  return { phone: { phoneId, name }, issue: await sealForSignIns(answer, issued, recipients, null) };
}

async function findLinkedName(env: Env, account: string, phoneId: string): Promise<string | null> {
  const status = await env.PHONE.get(env.PHONE.idFromName(phoneId)).findPhoneStatus(account, true);
  const isLinked = (await env.OWNER.get(env.OWNER.idFromName(account)).listPhones()).includes(phoneId);
  return status !== null && isLinked ? toPhoneName(phoneId, status.deviceName) : null;
}
