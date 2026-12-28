import { parseJsonObject } from "../shared/json-object.ts";
import { OWNER_PHONE_PARAM } from "../gateway/gateway-path.ts";
import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { SET_ID } from "../sets/set-oauth.ts";
import { SIGN_IN_ID } from "../sets/set-sign-ins.ts";
import { ID_RE } from "../shared/logic.ts";
import {
  AGENTS_AT_ONCE_MAX, type ClearPhoneRequest, type DisconnectAgentsRequest, type DisconnectConnectionRequest, type LinkPhoneRequest, type PauseRequest, type PhoneRequest, type RemoveAgentPhoneRequest,
  type RenameAgentPhoneRequest, type RevokeAppleSignInRequest, type SignOutAgentSignInRequest, type UpdatePhoneRequest,
} from "./owner-api.ts";

const ACTIVITY_BEFORE = "before";
const ACTIVITY_LIMIT = "limit";
const ACTIVITY_LIMIT_MAX = 200;
const ACTIVITY_PAGE_ENTRIES = 50;
const ACTIVITY_ENTRY = /^[1-9][0-9]{0,17}$/;
const ACTIVITY_COUNT = /^[1-9][0-9]{0,2}$/;
const TYPED_TEXT_MAX_CHARS = 200;

type Check = (value: unknown) => boolean;

const isText: Check = (value) => typeof value === "string" && value.length <= TYPED_TEXT_MAX_CHARS;
const isPhoneId: Check = (value) => typeof value === "string" && ID_RE.test(value);
const isAgentId: Check = (value) => typeof value === "string" && SET_ID.test(value);
const isSignInId: Check = (value) => typeof value === "string" && SIGN_IN_ID.test(value);
const isRef: Check = (value) => typeof value === "string" && CONNECTION_REF.test(value);
const isBoolean: Check = (value) => typeof value === "boolean";
const isAgentIds: Check = (value) => Array.isArray(value) && value.length > 0 && value.length <= AGENTS_AT_ONCE_MAX && value.every(isAgentId) && new Set(value).size === value.length;

function orNull(check: Check): Check {
  return (value) => value === null || check(value);
}

function buildParser<T extends object>(checks: Record<keyof T, Check>): (body: string) => T | null {
  const names = Object.keys(checks) as (keyof T & string)[];
  return (body) => {
    const value = parseJsonObject(body, "Dashboard request unreadable");
    if (value === null || Object.keys(value).length !== names.length) return null;
    return names.every((name) => Object.hasOwn(value, name) && checks[name](value[name])) ? value as T : null;
  };
}

export const parsePauseRequest = buildParser<PauseRequest>({ phoneId: isPhoneId, ref: orNull(isRef) });
export const parseDisconnectAgentsRequest = buildParser<DisconnectAgentsRequest>({ agentIds: isAgentIds });
export const parseSignOutAgentSignInRequest = buildParser<SignOutAgentSignInRequest>({ agentId: isAgentId, signInId: isSignInId });
export const parseRemoveAgentPhoneRequest = buildParser<RemoveAgentPhoneRequest>({ agentId: isAgentId, phoneId: isPhoneId });
export const parseRenameAgentPhoneRequest = buildParser<RenameAgentPhoneRequest>({ agentId: isAgentId, phoneId: isPhoneId, device: isText });
export const parseDisconnectConnectionRequest = buildParser<DisconnectConnectionRequest>({ phoneId: isPhoneId, ref: isRef });
export const parsePhoneRequest = buildParser<PhoneRequest>({ phoneId: isPhoneId });
export const parseClearPhoneRequest = buildParser<ClearPhoneRequest>({ phoneId: isPhoneId, what: (value) => value === "refusals" || value === "history" });
export const parseUpdatePhoneRequest = buildParser<UpdatePhoneRequest>({ phoneId: isPhoneId, name: isText, isOfferedToAgents: isBoolean });
export const parseRevokeAppleSignInRequest = buildParser<RevokeAppleSignInRequest>({ isDeletingAccount: (value) => value === true });
export const parseLinkPhoneRequest = buildParser<LinkPhoneRequest>({ code: isText, replacedPhoneId: orNull(isPhoneId) });

export interface ActivityQuery {
  phoneId: string;
  search: string;
}

export function parsePhoneQuery(params: URLSearchParams): string | null {
  const phoneId = params.get(OWNER_PHONE_PARAM);
  return params.size === 1 && phoneId !== null && ID_RE.test(phoneId) ? phoneId : null;
}

const ACTIVITY_QUERY: Record<string, (value: string) => boolean> = {
  [OWNER_PHONE_PARAM]: (value) => ID_RE.test(value),
  [ACTIVITY_BEFORE]: (value) => ACTIVITY_ENTRY.test(value),
  [ACTIVITY_LIMIT]: (value) => ACTIVITY_COUNT.test(value) && Number(value) <= ACTIVITY_LIMIT_MAX,
};

export function parseActivityQuery(params: URLSearchParams): ActivityQuery | null {
  const names = [...params.keys()];
  const phoneId = params.get(OWNER_PHONE_PARAM);
  const isReadable = new Set(names).size === names.length && [...params].every(([name, value]) => Object.hasOwn(ACTIVITY_QUERY, name) && ACTIVITY_QUERY[name](value));
  if (!isReadable || phoneId === null) return null;
  const search = new URLSearchParams();
  const before = params.get(ACTIVITY_BEFORE);
  if (before !== null) search.set(ACTIVITY_BEFORE, before);
  search.set(ACTIVITY_LIMIT, params.get(ACTIVITY_LIMIT) ?? String(ACTIVITY_PAGE_ENTRIES));
  return { phoneId, search: search.toString() };
}
