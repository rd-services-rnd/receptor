import { parseJsonObject } from "../shared/json-object.ts";
import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { toCount, isJsonObject, toTime } from "../shared/logic.ts";
import type { ActivityEntry, PhoneConnection } from "./owner-api.ts";

type SignIn = PhoneConnection["signIn"];
const SIGN_IN_STATES: readonly SignIn["state"][] = ["valid", "ends_soon", "signed_out", "unknown"];

export function parsePhoneConnections(text: string): Omit<PhoneConnection, "agentId">[] | null {
  const value = parseJsonObject(text, "Phone answer to a dashboard read unreadable");
  if (value === null || !Array.isArray(value.connections)) return null;
  const connections = value.connections.map(parseConnection);
  return connections.every((connection) => connection !== null) ? connections : null;
}

export function parseActivityPage(text: string): { entries: ActivityEntry[]; hasMore: boolean } | null {
  const value = parseJsonObject(text, "Phone answer to a dashboard read unreadable");
  if (value === null || !Array.isArray(value.entries)) return null;
  const entries = value.entries.map(parseEntry);
  return entries.every((entry) => entry !== null) ? { entries, hasMore: value.more === true } : null;
}

function parseConnection(value: unknown): Omit<PhoneConnection, "agentId"> | null {
  if (!isJsonObject(value) || typeof value.ref !== "string" || !CONNECTION_REF.test(value.ref) || typeof value.name !== "string" || typeof value.isPaused !== "boolean") return null;
  return {
    ref: value.ref,
    name: value.name,
    client: toText(value.client),
    mode: toText(value.mode),
    isPaused: value.isPaused,
    createdMs: toTime(value.createdMs),
    signedInMs: toTime(value.signedInMs),
    lastGoodCallMs: toTime(value.lastGoodCallMs),
    lastRefusal: parseLastRefusal(value.lastRefusal),
    signIn: parseSignIn(value.signIn),
    callsToday: toCount(value.callsToday),
  };
}

function parseLastRefusal(value: unknown): PhoneConnection["lastRefusal"] {
  if (!isJsonObject(value) || typeof value.reason !== "string") return null;
  const atMs = toTime(value.atMs);
  return atMs === null ? null : { atMs, reason: value.reason };
}

function parseSignIn(value: unknown): SignIn {
  const signIn = isJsonObject(value) ? value : {};
  return {
    state: SIGN_IN_STATES.find((state) => state === signIn.state) ?? "unknown",
    reason: toText(signIn.reason),
    refreshExpiresMs: toTime(signIn.refreshExpiresMs),
    lastRefreshMs: toTime(signIn.lastRefreshMs),
  };
}

function parseEntry(value: unknown): ActivityEntry | null {
  if (!isJsonObject(value) || !Number.isSafeInteger(value.seq) || typeof value.action !== "string") return null;
  const ts = toTime(value.ts);
  if (ts === null) return null;
  return { seq: value.seq as number, ts, action: value.action, connection: toText(value.connection), detail: toText(value.detail), outcome: toText(value.outcome) };
}

function toText(value: unknown): string | null {
  return typeof value === "string" ? value : null;
}
