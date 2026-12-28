import { ACCOUNT_PHONES_MAX } from "../owner/account-phones.ts";
import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { parseDeviceName } from "../phone/phone-status.ts";
import { ID_RE, isJsonObject } from "../shared/logic.ts";
import { isHandle, type Member, type PhoneAccess, type Seal } from "./set-members.ts";

const SEALED = /^[A-Za-z0-9_-]+$/;
const SENDER = /^[A-Za-z0-9_-]{87}$/;

function isConnectionRef(value: unknown): boolean {
  return typeof value === "string" && CONNECTION_REF.test(value);
}

export function isSeal(value: unknown): value is Seal {
  return isJsonObject(value) && typeof value.sealed === "string" && SEALED.test(value.sealed)
    && (value.sender === undefined || (typeof value.sender === "string" && SENDER.test(value.sender)));
}

function isRefreshLock({ lock, deadlineMs }: Record<string, unknown>): boolean {
  return typeof lock === "string" && Number.isSafeInteger(deadlineMs);
}

function isPhoneAccess(value: unknown): value is PhoneAccess {
  if (!isJsonObject(value)) return false;
  if (value.kind === "signed_out") return true;
  return typeof value.tokenRef === "string" && Number.isSafeInteger(value.expiresAtMs) && (value.kind === "active" || (value.kind === "refreshing" && isRefreshLock(value)));
}

function isSeals(value: unknown): value is Member["seals"] {
  return isJsonObject(value) && Object.values(value).every((seal) => seal === null || isSeal(seal));
}

export function isMember(value: unknown): value is Member {
  return isJsonObject(value) && (value.connectionRef === undefined || isConnectionRef(value.connectionRef)) && typeof value.membership === "string"
    && Number.isSafeInteger(value.joinedAtMs) && typeof value.phoneId === "string" && ID_RE.test(value.phoneId) && isHandle(value.device)
    && typeof value.name === "string" && parseDeviceName(value.name) === value.name && isPhoneAccess(value.access) && isSeals(value.seals);
}

export function isRoster(value: unknown): value is Member[] {
  return Array.isArray(value) && value.length <= ACCOUNT_PHONES_MAX && value.every(isMember)
    && new Set(value.map((member) => member.device)).size === value.length && new Set(value.map((member) => member.phoneId)).size === value.length;
}
