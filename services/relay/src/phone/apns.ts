import { decodePkcs8Base64 } from "../shared/es256.ts";
import { isJsonObject } from "../shared/logic.ts";
import { type ApnsToken, isFreshApnsToken } from "./apns-token.ts";
import {
  WAKE_TIMEOUT_MS,
  APNS_PAYLOAD_FIELDS,
  ApnsEnvironment,
  parseApnsEnvironment,
  parseTrimmedPrintableAscii,
  WakeKind,
} from "./push-token.ts";

export interface ApnsEnv {
  APNS_ENVIRONMENT?: string;
  APNS_TEAM_ID?: string;
  APNS_KEY_ID?: string;
  APNS_TOPIC?: string;
  APNS_PRIVATE_KEY?: string;
}

export interface ApnsConfig {
  teamId: string;
  keyId: string;
  topic: string;
  privateKey: Uint8Array;
}

export type ApnsConfigState =
  | { kind: "configured"; config: ApnsConfig }
  | { kind: "unset" }
  | { kind: "invalid" };

export const APNS_HOSTS: Record<ApnsEnvironment, string> = {
  [ApnsEnvironment.Sandbox]: "https://api.sandbox.push.apple.com",
  [ApnsEnvironment.Production]: "https://api.push.apple.com",
};

export const APNS_EXPIRATION_SECONDS = 30;
export const APNS_FETCH_TIMEOUT_MS = 10_000;
const TOO_MANY_REQUESTS = 429;
const WAKE_ALERT = {
  title: "Receptor",
  body: "An AI app is waiting to reach your iPhone. Open Receptor to connect.",
} as const;

export type ApnsSendResult =
  | { kind: "sent"; uniqueId: string | null }
  | { kind: "throttled"; reason: string | null }
  | { kind: "invalid-token"; status: number; reason: string | null }
  | { kind: "failed"; status: number | null; reason: string | null };

export interface ApnsPushRequest {
  deviceToken: string;
  apnsEnv: ApnsEnvironment;
  wakeId: string;
  wakeKind: WakeKind;
  phoneId: string;
  sentAtMs: number;
  deadlineMs?: number;
  readyApp?: string;
}

export interface ApnsSender {
  send(request: ApnsPushRequest): Promise<ApnsSendResult>;
}

const APNS_ID_RE = /^[A-Za-z0-9]{10}$/;
const APNS_UNIQUE_ID_RE = /^[A-Za-z0-9-]{1,64}$/;
const INVALID_TOKEN_REASONS: ReadonlySet<string> = new Set(["BadDeviceToken", "Unregistered"]);

function hasValue(value: string | undefined): boolean {
  return value !== undefined && value !== "";
}

export function parseApnsConfig(env: ApnsEnv): ApnsConfigState {
  if (!hasValue(env.APNS_TEAM_ID) && !hasValue(env.APNS_KEY_ID) && !hasValue(env.APNS_PRIVATE_KEY)) {
    return { kind: "unset" };
  }
  const environment = parseApnsEnvironment(env.APNS_ENVIRONMENT);
  const teamId = env.APNS_TEAM_ID ?? "";
  const keyId = env.APNS_KEY_ID ?? "";
  const topic = parseTrimmedPrintableAscii(env.APNS_TOPIC);
  const privateKey = decodePkcs8Base64(env.APNS_PRIVATE_KEY ?? "");
  if (
    (env.APNS_ENVIRONMENT !== undefined && environment === null) ||
    !APNS_ID_RE.test(teamId) ||
    !APNS_ID_RE.test(keyId) ||
    topic === null ||
    privateKey === null
  ) {
    console.warn("APNs configuration unreadable");
    return { kind: "invalid" };
  }
  return {
    kind: "configured",
    config: {
      teamId,
      keyId,
      topic,
      privateKey,
    },
  };
}

export function buildApnsPayload(wakeId: string, wakeKind: WakeKind, sentAtMs: number, deadlineMs = sentAtMs + WAKE_TIMEOUT_MS, readyApp?: string): Record<string, unknown> {
  if (wakeKind === WakeKind.LiveActivity) {
    return { aps: {
      timestamp: Math.floor(sentAtMs / 1000),
      event: "start",
      "attributes-type": "WakeAttributes",
      attributes: { wakeId, sentAtMs, deadlineMs },
      "content-state": readyApp === undefined ? { phase: "connecting" } : { phase: "connected", agentName: readyApp },
      alert: readyApp === undefined ? WAKE_ALERT : { title: `${readyApp} is connected`, body: "Tap to ask your first question." },
      "input-push-token": 1,
      "stale-date": Math.floor(deadlineMs / 1000),
    } };
  }
  if (wakeKind === WakeKind.Background) {
    return {
      [APNS_PAYLOAD_FIELDS.aps]: { [APNS_PAYLOAD_FIELDS.contentAvailable]: 1 },
      [APNS_PAYLOAD_FIELDS.wake]: wakeId,
      [APNS_PAYLOAD_FIELDS.wakeKind]: WakeKind.Background,
      [APNS_PAYLOAD_FIELDS.sentAtMs]: sentAtMs,
    };
  }
  return {
    [APNS_PAYLOAD_FIELDS.aps]: {
      alert: WAKE_ALERT,
      sound: "default",
      "mutable-content": 1,
      [APNS_PAYLOAD_FIELDS.contentAvailable]: 1,
    },
    [APNS_PAYLOAD_FIELDS.wake]: wakeId,
    [APNS_PAYLOAD_FIELDS.wakeKind]: WakeKind.Alert,
    [APNS_PAYLOAD_FIELDS.sentAtMs]: sentAtMs,
  };
}

function findApnsUniqueId(response: Response, request: ApnsPushRequest): string | null {
  const uniqueId = response.headers.get("apns-unique-id");
  if (uniqueId && containsIdentifier(uniqueId, request)) return null;
  return uniqueId !== null && APNS_UNIQUE_ID_RE.test(uniqueId) ? uniqueId : null;
}

function containsIdentifier(value: string, request: ApnsPushRequest): boolean {
  const lower = value.toLowerCase();
  return lower.includes(request.deviceToken.toLowerCase()) || lower.includes(request.phoneId.toLowerCase());
}

async function readApnsReason(response: Response, request: ApnsPushRequest): Promise<string | null> {
  try {
    const body: unknown = await response.json();
    if (!isJsonObject(body) || typeof body.reason !== "string") return null;
    if (containsIdentifier(body.reason, request)) return null;
    const reason = body.reason.trim().slice(0, 128);
    if (!/^[A-Z][A-Za-z0-9]*$/.test(reason) || /[a-f0-9]{12}/i.test(reason)) return null;
    return reason.length > 0 ? reason : null;
  } catch {
    console.warn("APNs reply body unreadable");
    return null;
  }
}

export function createApnsSender(
  config: Pick<ApnsConfig, "topic">,
  getToken: () => Promise<ApnsToken | null>,
  options?: { fetch?: typeof globalThis.fetch; nowMs?: () => number; timeoutMs?: number },
): ApnsSender {
  const doFetch = options?.fetch ?? globalThis.fetch;
  const nowMs = options?.nowMs ?? (() => Date.now());
  const timeoutMs = options?.timeoutMs ?? APNS_FETCH_TIMEOUT_MS;
  let cachedToken: ApnsToken | null = null;

  return {
    async send(request: ApnsPushRequest): Promise<ApnsSendResult> {
      const currentMs = nowMs();
      if (cachedToken === null || !isFreshApnsToken(cachedToken, currentMs)) cachedToken = await getToken();
      if (cachedToken === null) return { kind: "failed", status: null, reason: null };
      const headers: Record<string, string> = {
        authorization: `bearer ${cachedToken.token}`,
        "apns-topic": config.topic,
        "apns-push-type": request.wakeKind,
        "apns-priority": request.wakeKind === WakeKind.Background ? "5" : "10",
        "apns-expiration": String(Math.floor(currentMs / 1000) + APNS_EXPIRATION_SECONDS),
        "content-type": "application/json",
      };
      if (request.wakeKind === WakeKind.LiveActivity) {
        headers["apns-topic"] = config.topic + ".push-type.liveactivity";
        headers["apns-expiration"] = String(Math.floor((request.deadlineMs ?? request.sentAtMs + WAKE_TIMEOUT_MS) / 1000));
      }
      if (request.wakeKind === WakeKind.Alert) {
        headers["apns-collapse-id"] = `wake-${request.phoneId}`;
      }
      let response: Response;
      try {
        response = await doFetch(`${APNS_HOSTS[request.apnsEnv]}/3/device/${request.deviceToken}`, {
          method: "POST",
          headers,
          body: JSON.stringify(buildApnsPayload(request.wakeId, request.wakeKind, request.sentAtMs, request.deadlineMs, request.readyApp)),
          signal: AbortSignal.timeout(timeoutMs),
        });
      } catch {
        console.warn("APNs push failed: status=none reason=network");
        return { kind: "failed", status: null, reason: null };
      }
      if (response.status === 200) return { kind: "sent", uniqueId: findApnsUniqueId(response, request) };
      const reason = await readApnsReason(response, request);
      const wrongActivityTopic = request.wakeKind === WakeKind.LiveActivity && reason === "DeviceTokenNotForTopic";
      if (response.status === 410 || (response.status === 400 && reason !== null && (INVALID_TOKEN_REASONS.has(reason) || wrongActivityTopic))) {
        return { kind: "invalid-token", status: response.status, reason };
      }
      console.warn(`APNs push failed: status=${response.status} reason=${reason ?? "unknown"}`);
      if (response.status === TOO_MANY_REQUESTS) return { kind: "throttled", reason };
      return { kind: "failed", status: response.status, reason };
    },
  };
}
