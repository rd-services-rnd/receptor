import { parseJsonObject } from "../shared/json-object.ts";
import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { RelayRefusalKind } from "../phone/phone-status.ts";
import type { Env } from "../env.ts";
import { GatewayPurpose } from "../gateway/gateway-frame.ts";
import { MCP_PATH, TOKEN_PATH } from "../gateway/gateway-path.ts";
import { discardPhoneReply, forwardToOwnedPhone, saveRelayRefusal } from "../gateway/gateway-forward.ts";
import { PHONE_ANSWER_MAX_BYTES, readPhoneReplyText } from "../gateway/phone-reply-text.ts";
import { createAddition } from "./set-addition.ts";
import type { Recipient } from "./set-joins.ts";
import type { PhoneIssue, Seal } from "./set-members.ts";
import { findSetSecret, type PhoneTokens, sealPhone } from "./set-seal.ts";

export const CONNECTION_REF_FIELD = "connection_ref";
export const SET_SUPPORT = "x-receptor-device-sets";
export const SET_VERSION = "1";
export const READ_ON = "x-receptor-read-on";
export const SET_SOCKET = "device-set-v1";

export function supportsSets(env: Env, headers: Headers): boolean {
  return headers.get(SET_SUPPORT) === SET_VERSION && findSetSecret(env) !== null;
}

export interface PhoneAddress {
  id: string;
  account: string;
  phoneId: string;
  origin: string;
}

export interface PhoneContext extends PhoneAddress {
  key: string;
}

export interface IssuedTokens {
  connectionRef?: string;
  expiresAtMs: number;
  tokens: PhoneTokens;
}

export async function sealForSignIns({ id, phoneId }: PhoneAddress, issued: IssuedTokens, recipients: readonly Recipient[], key: string | null): Promise<PhoneIssue> {
  const { tokens, ...issue } = issued;
  async function sealFor({ publicKey }: Recipient): Promise<Seal> {
    if (publicKey !== null) {
      const addition = await createAddition(publicKey);
      return { sealed: await sealPhone(addition.key, id, phoneId, tokens), sender: addition.sender };
    }
    if (key === null) throw new Error("Unfinished sign-in has no key to seal with");
    return { sealed: await sealPhone(key, id, phoneId, tokens) };
  }
  const seals = await Promise.all(recipients.map(async (recipient) => [recipient.id, await sealFor(recipient)] as const));
  return { ...issue, seals: Object.fromEntries(seals) };
}

async function readTokenReply(res: Response): Promise<Record<string, unknown> | null> {
  const text = await readPhoneReplyText(res, PHONE_ANSWER_MAX_BYTES);
  return text === null ? null : parseJsonObject(text, "Gateway token reply unreadable");
}

export async function redeemPhone(env: Env, { account, phoneId, origin }: PhoneAddress, clientId: string, fields: Record<string, string>, deadlineMs?: number): Promise<IssuedTokens | "signed_out" | "not_sent"> {
  const body = new URLSearchParams({ ...fields, client_id: clientId, resource: origin + MCP_PATH }).toString();
  const isRefresh = fields.grant_type === "refresh_token";
  const retry = isRefresh ? "not_sent" : "signed_out";
  const result = await forwardToOwnedPhone(env, phoneId, account, "POST", new URL(TOKEN_PATH, origin),
    { "content-type": "application/x-www-form-urlencoded", [SET_SUPPORT]: SET_VERSION }, body, GatewayPurpose.DeviceSet, undefined, undefined, deadlineMs);
  await saveRelayRefusal(env, phoneId, result);
  if (result.kind === "not-linked") return "signed_out";
  if (result.res.status !== 200) {
    if (isRefresh) {
      if (result.res.status === 401) {
        await discardPhoneReply(result.res);
        return "signed_out";
      }
      if (result.res.status === 400 && (await readTokenReply(result.res))?.error === "invalid_grant") return "signed_out";
      if (!result.res.bodyUsed) await discardPhoneReply(result.res);
      return "not_sent";
    }
    await discardPhoneReply(result.res);
    if (result.refusal === RelayRefusalKind.WakeTimeout || result.refusal === RelayRefusalKind.Offline) return "not_sent";
    return result.res.status === 429 && result.refusal !== null ? "not_sent" : "signed_out";
  }
  const data = await readTokenReply(result.res);
  if (!data) return retry;
  const { access_token: access, refresh_token: refresh, expires_in: seconds } = data;
  if (typeof access !== "string" || !access || typeof refresh !== "string" || !refresh ||
      typeof seconds !== "number" || !Number.isSafeInteger(seconds) || seconds < 0 || (!isRefresh && seconds === 0)) return retry;
  const ref = data[CONNECTION_REF_FIELD];
  if (ref !== undefined && (typeof ref !== "string" || !CONNECTION_REF.test(ref))) return retry;
  return { ...(ref && { connectionRef: ref }), expiresAtMs: Date.now() + seconds * 1000, tokens: { access, refresh, clientId } };
}
