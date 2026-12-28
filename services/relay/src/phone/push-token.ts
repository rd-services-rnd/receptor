import { isJsonObject } from "../shared/logic.ts";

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
