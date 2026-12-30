import { isJsonObject } from "../shared/logic.ts";

export const ACTIVITY_TOKEN_PATH = "/v1/phone/activity-token";
export const ACTIVITY_TOKEN_FIELDS = ["platform", "activityToken", "apnsEnv", "bundleId"] as const;
export const ACTIVITY_GRACE_MS = 8_000;
export const PUSH_TOKEN_PATH = "/v1/phone/push-token";
export const PUSH_TOKEN_FIELDS = ["platform", "apnsToken", "apnsEnv", "bundleId"] as const;
export const WAKE_TIMEOUT_MS = 20_000;
export const SILENT_GRACE_MS = 6_000;

export enum ApnsEnvironment {
  Production = "production",
  Sandbox = "sandbox",
}

export enum WakeKind {
  Background = "background",
  LiveActivity = "liveactivity",
  Alert = "alert",
}

export const APNS_PAYLOAD_FIELDS = {
  aps: "aps",
  contentAvailable: "content-available",
  wake: "wake",
  wakeKind: "wakeKind",
  sentAtMs: "sentAtMs",
} as const;

export interface PushTokenRegistration {
  platform: "ios";
  apnsToken: string;
  apnsEnv: ApnsEnvironment;
  bundleId: string;
}

const APNS_TOKEN_RE = /^[0-9a-fA-F]{64,256}$/;
const PRINTABLE_ASCII_RE = /^[\x21-\x7e]{1,255}$/;
const APNS_ENVIRONMENTS: ReadonlySet<string> = new Set(Object.values(ApnsEnvironment));

export function parseApnsEnvironment(value: unknown): ApnsEnvironment | null {
  return typeof value === "string" && APNS_ENVIRONMENTS.has(value) ? (value as ApnsEnvironment) : null;
}

export function parseTrimmedPrintableAscii(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  return PRINTABLE_ASCII_RE.test(trimmed) ? trimmed : null;
}

export function parsePushTokenRegistration(body: unknown): PushTokenRegistration | null {
  if (!isJsonObject(body)) return null;
  const keys = Object.keys(body);
  if (keys.length !== PUSH_TOKEN_FIELDS.length || !PUSH_TOKEN_FIELDS.every((field) => Object.hasOwn(body, field))) {
    return null;
  }
  if (body.platform !== "ios") return null;
  if (typeof body.apnsToken !== "string" || body.apnsToken.length % 2 !== 0 || !APNS_TOKEN_RE.test(body.apnsToken)) {
    return null;
  }
  const apnsEnv = parseApnsEnvironment(body.apnsEnv);
  const bundleId = parseTrimmedPrintableAscii(body.bundleId);
  if (apnsEnv === null || bundleId === null) return null;
  return {
    platform: "ios",
    apnsToken: body.apnsToken.toLowerCase(),
    apnsEnv,
    bundleId,
  };
}

export interface ActivityTokenRegistration extends Omit<PushTokenRegistration, "apnsToken"> {
  activityToken: string;
}

export function parseActivityTokenRegistration(body: unknown): ActivityTokenRegistration | null {
  if (!isJsonObject(body) || Object.keys(body).length !== ACTIVITY_TOKEN_FIELDS.length ||
    !ACTIVITY_TOKEN_FIELDS.every(field => Object.hasOwn(body, field))) return null;
  const { platform, activityToken } = body;
  const apnsEnv = parseApnsEnvironment(body.apnsEnv);
  const bundleId = parseTrimmedPrintableAscii(body.bundleId);
  if (platform !== "ios" || !apnsEnv || !bundleId || typeof activityToken !== "string" ||
    !/^(?:[0-9a-fA-F]{2})+$/.test(activityToken)) return null;
  return { platform, activityToken: activityToken.toLowerCase(), apnsEnv, bundleId };
}
