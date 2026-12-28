import { PhoneResult } from "../api/owner-api.ts";
import type { Env } from "../env.ts";
import { discardPhoneReply, forwardToOwnedPhone } from "../gateway/gateway-forward.ts";
import { GatewayPurpose } from "../gateway/gateway-frame.ts";
import { NARROW_PATH } from "../gateway/gateway-path.ts";
import { PHONE_ANSWER_MAX_BYTES, readPhoneReplyText } from "../gateway/phone-reply-text.ts";
import { GATEWAY_TIMEOUT, isRetryReply } from "../gateway/retry-reply.ts";
import { JSON_TYPE } from "../shared/json-reply.ts";
import { type NarrowCommand, NarrowKind, parseNarrowResult, parseNarrowSigningKey, signNarrowCommand } from "./narrow-command.ts";

const REPLY_TIMEOUT_MS = 10_000;
const HEADERS = { accept: JSON_TYPE, "content-type": JSON_TYPE };

export async function narrowPhone(env: Env, origin: string, accountId: string, phoneId: string, command: NarrowCommand): Promise<PhoneResult> {
  const signing = await parseNarrowSigningKey(env);
  if (signing.kind !== "key") return PhoneResult.NotSetUp;
  const issued = await env.PHONE.get(env.PHONE.idFromName(phoneId)).issueNarrowSeq(Date.now());
  if (issued.kind === "exhausted") return PhoneResult.NotSetUp;
  const body = JSON.stringify(await signNarrowCommand(signing.key, phoneId, issued.seq, command));
  const reply = await forwardToOwnedPhone(env, phoneId, accountId, "POST", new URL(NARROW_PATH, origin), HEADERS, body, GatewayPurpose.Narrow, undefined, REPLY_TIMEOUT_MS);
  return reply.kind === "not-linked" ? PhoneResult.Offline : toNarrowResult(reply.res);
}

export async function toNarrowResult(res: Response): Promise<PhoneResult> {
  if (res.status !== 200) await discardPhoneReply(res);
  if (isRetryReply(res)) return res.status === GATEWAY_TIMEOUT[0] ? PhoneResult.NoAnswer : PhoneResult.Offline;
  const result = res.status === 200 ? parseNarrowResult(await readPhoneReplyText(res, PHONE_ANSWER_MAX_BYTES) ?? "") : null;
  if (result === null) console.warn("Narrow reply from the phone unreadable");
  if (result === null) return PhoneResult.NeedsUpdate;
  return result === "applied" ? PhoneResult.Done : PhoneResult.Refused;
}

export async function disconnectConnection(env: Env, accountId: string, phoneId: string, ref: string): Promise<PhoneResult> {
  const phone = env.PHONE.get(env.PHONE.idFromName(phoneId));
  const isEnding = await env.OWNER.get(env.OWNER.idFromName(accountId)).removePhoneFromAgents(phoneId, ref) || await phone.queueOwnerEnding(accountId, ref, NarrowKind.Revoke);
  if (!isEnding) return PhoneResult.Offline;
  return phone.waitForEnding(ref, NarrowKind.Revoke);
}

export async function disconnectPhone(env: Env, origin: string, accountId: string, phoneId: string): Promise<PhoneResult> {
  await env.OWNER.get(env.OWNER.idFromName(accountId)).removePhoneFromAgents(phoneId);
  return narrowPhone(env, origin, accountId, phoneId, { kind: NarrowKind.DisconnectAll });
}
