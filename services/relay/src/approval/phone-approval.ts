import { buildPkceChallenge } from "../shared/logic.ts";
import type { Env } from "../env.ts";
import { discardPhoneReply, forwardToOwnedPhone, type PhoneReply } from "../gateway/gateway-forward.ts";
import { GatewayPurpose } from "../gateway/gateway-frame.ts";
import { AUTHORIZE_PATH, AUTHORIZE_WAIT_PATH, MCP_PATH } from "../gateway/gateway-path.ts";
import { PHONE_ANSWER_MAX_BYTES, readPhoneReplyText } from "../gateway/phone-reply-text.ts";
import { JSON_TYPE } from "../shared/json-reply.ts";
import { UncountedRequest } from "../usage/uncounted-requests.ts";
import type { ApprovalFlow, FreshSecrets } from "./approval-flow.ts";
import { APPROVAL_HEADER, RECEIPT_TIMEOUT_MS } from "./approval-reason.ts";
import type { PhoneAnswer } from "./phone-answer.ts";
import { parsePhoneReply } from "./phone-reply.ts";
import { dropSignInStart } from "./sign-in-start.ts";

export interface ApprovalNotice {
  connectionRef?: string;
  id: string;
  name: string;
  ttlMs: number;
}

export interface PhoneAsker {
  env: Env;
  origin: string;
  account: string;
}

export async function buildPhoneQuery(kept: string, { nonce, verifier }: FreshSecrets, origin: string): Promise<string> {
  const query = new URLSearchParams(kept);
  dropSignInStart(query);
  query.set("code_challenge", await buildPkceChallenge(verifier));
  query.set("state", nonce);
  query.set("resource", origin + MCP_PATH);
  return query.toString();
}

export async function askPhone(request: PhoneAsker, { query, nonce, verifier, phoneId }: ApprovalFlow, notice: ApprovalNotice): Promise<PhoneAnswer> {
  const target = new URL(AUTHORIZE_PATH, request.origin);
  target.search = await buildPhoneQuery(query, { nonce, verifier }, request.origin);
  return forward(request, phoneId, target, { [APPROVAL_HEADER]: JSON.stringify(notice) }, RECEIPT_TIMEOUT_MS);
}

export function checkWithPhone(request: PhoneAsker, phoneId: string, pending: string): Promise<PhoneAnswer> {
  const target = new URL(AUTHORIZE_WAIT_PATH, request.origin);
  target.searchParams.set("id", pending);
  return forward(request, phoneId, target, {});
}

async function forward({ env, account }: PhoneAsker, phoneId: string, target: URL, headers: Record<string, string>, timeoutMs?: number): Promise<PhoneAnswer> {
  if (!await env.OWNER.get(env.OWNER.idFromName(account)).admitUncounted(UncountedRequest.SignIn, Date.now())) return { kind: "unreachable" };
  const sent = { accept: JSON_TYPE, ...headers };
  const reply = await forwardToOwnedPhone(env, phoneId, account, "GET", target, sent, "", GatewayPurpose.DeviceSet, undefined, timeoutMs);
  return reply.kind === "not-linked" ? { kind: "refused", reason: "offline" } : readAnswer(reply);
}

async function readAnswer({ res }: Extract<PhoneReply, { kind: "reply" }>): Promise<PhoneAnswer> {
  const text = res.status === 200 || res.status === 400 ? await readPhoneReplyText(res, PHONE_ANSWER_MAX_BYTES) ?? "" : "";
  if (!res.bodyUsed) await discardPhoneReply(res);
  return parsePhoneReply({ status: res.status, headers: res.headers, text });
}
