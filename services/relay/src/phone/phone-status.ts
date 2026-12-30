import { UNSEEN } from "../shared/client-name.ts";
import { isJsonObject } from "../shared/json-object.ts";

export enum RelayRefusalKind {
  Offline = "offline",
  WakeTimeout = "wake_timeout",
  NoAnswer = "no_answer",
  EarlierInstall = "earlier_install",
  OverLimit = "over_limit",
}

export interface RelayRefusal {
  latestMs: number;
  count: number;
}

export type RelayRefusals = Partial<Record<RelayRefusalKind, RelayRefusal>>;

export const PLATFORM_HEADER = "receptor-platform";

export const PLATFORMS = ["android", "ios"] as const;

interface PhonePlatform {
  platform?: typeof PLATFORMS[number];
}

function parsePlatform(value: unknown): PhonePlatform {
  const platform = PLATFORMS.find(item => item === value);
  return platform ? { platform } : {};
}

export interface PhoneSeen extends PhonePlatform {
  deviceSets?: true;
  namedApprovals?: true;
  lastSeenMs: number;
  appVersion: string | null;
  deviceName: string | null;
}

export interface EnrolledPhone extends PhonePlatform {
  accountId: string | null;
  addedAtMs: number;
}

export interface PhoneStatus extends PhonePlatform {
  hidden?: boolean;
  isConnected: boolean;
  isAsleep?: boolean;
  lastSeenMs: number | null;
  appVersion: string | null;
  deviceName: string | null;
  refusals: RelayRefusals;
  agentsToDrop: number;
}

export enum PhoneSocketHeader {
  AppVersion = "receptor-app-version",
  DeviceName = "receptor-device-name",
}

const APP_VERSION = /^[0-9A-Za-z][0-9A-Za-z.+-]{0,31}$/;
const DEVICE_NAME_MAX_CHARS = 64;
const KINDS: ReadonlySet<string> = new Set(Object.values(RelayRefusalKind));

export function parseAppVersion(value: string | null): string | null {
  return value !== null && APP_VERSION.test(value) ? value : null;
}

export function parseDeviceName(value: string | null): string | null {
  const name = value?.trim() ?? "";
  if (name === "" || UNSEEN.test(name) || [...name].length > DEVICE_NAME_MAX_CHARS) return null;
  return name;
}

export function buildPhoneStatus(seen: PhoneSeen | null, choice: unknown, isConnected: boolean, nowMs: number): Omit<PhoneStatus, "refusals" | "agentsToDrop"> {
  const picked = isJsonObject(choice) ? choice : {};
  const alias = typeof picked.name === "string" ? parseDeviceName(picked.name) : null;
  return {
    isConnected,
    ...(seen?.platform && { platform: seen.platform }),
    lastSeenMs: isConnected ? nowMs : seen?.lastSeenMs ?? null,
    appVersion: seen?.appVersion ?? null,
    deviceName: alias ?? seen?.deviceName ?? null,
    ...(picked.hidden === true && { hidden: true }),
  };
}

export function buildPhoneSeen(headers: Headers, nowMs: number): PhoneSeen {
  return {
    ...parsePlatform(headers.get(PLATFORM_HEADER)),
    lastSeenMs: nowMs,
    appVersion: parseAppVersion(headers.get(PhoneSocketHeader.AppVersion)),
    deviceName: parseDeviceName(headers.get(PhoneSocketHeader.DeviceName)),
  };
}

export function parseStoredPhoneSeen(value: unknown): PhoneSeen | null {
  if (!isJsonObject(value) || !isTime(value.lastSeenMs)) return null;
  return {
    ...parsePlatform(value.platform),
    ...(value.deviceSets === true && { deviceSets: true }),
    ...(value.namedApprovals === true && { namedApprovals: true }),
    lastSeenMs: value.lastSeenMs,
    appVersion: typeof value.appVersion === "string" ? parseAppVersion(value.appVersion) : null,
    deviceName: typeof value.deviceName === "string" ? parseDeviceName(value.deviceName) : null,
  };
}

export function parseStoredRelayRefusals(value: unknown): RelayRefusals {
  if (!isJsonObject(value)) return {};
  const refusals: RelayRefusals = {};
  for (const [kind, refusal] of Object.entries(value)) {
    if (!KINDS.has(kind) || !isJsonObject(refusal) || !isTime(refusal.latestMs) || !isCount(refusal.count)) continue;
    refusals[kind as RelayRefusalKind] = { latestMs: refusal.latestMs, count: refusal.count };
  }
  return refusals;
}

export function addRelayRefusal(refusals: RelayRefusals, kind: RelayRefusalKind, nowMs: number): RelayRefusals {
  return { ...refusals, [kind]: { latestMs: nowMs, count: (refusals[kind]?.count ?? 0) + 1 } };
}

function isTime(value: unknown): value is number {
  return typeof value === "number" && Number.isSafeInteger(value) && value > 0;
}

function isCount(value: unknown): value is number {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0;
}

export function clearRelayRefusalCounts(refusals: RelayRefusals): RelayRefusals {
  return Object.fromEntries(Object.entries(refusals).map(([kind, refusal]) => [kind, { ...refusal, count: 0 }]));
}
