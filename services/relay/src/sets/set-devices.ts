import type { AgentSetDO } from "./agent-set.ts";
import type { Env } from "../env.ts";
import { result, toolError, type Call } from "./set-protocol.ts";

type Roster = NonNullable<ReturnType<AgentSetDO["roster"]>>;
const LIST = "receptor devices";
const LIST_JSON = LIST + " --json";
export const UNAVAILABLE = 69;
const TIMED_OUT = 124;
const OTHER_DEVICE = "Don't use another device instead unless the owner says so.";

export enum UnansweredReason {
  Offline = "device-offline",
  SignedOut = "device-signed-out",
  WakeTimeout = "wake_timeout",
  Unknown = "outcome_unknown",
}

export const UNANSWERED_EXITS: Record<UnansweredReason, number> = {
  [UnansweredReason.Offline]: UNAVAILABLE,
  [UnansweredReason.SignedOut]: UNAVAILABLE,
  [UnansweredReason.WakeTimeout]: UNAVAILABLE,
  [UnansweredReason.Unknown]: TIMED_OUT,
};

export const DEVICE_STATUSES = ["online", "asleep", "offline", "waiting_approval", "signed_out", "update_needed"] as const;
type Status = typeof DEVICE_STATUSES[number];

export function isDeviceList(name: unknown, cmd: unknown): boolean {
  return name === "exec" && (cmd === LIST || cmd === LIST_JSON);
}

export async function listDevices(env: Env, roster: Roster) {
  return Promise.all(roster.members.map(async ({ phoneId, name, device, signedOut }) => {
    const phone = env.PHONE.get(env.PHONE.idFromName(phoneId));
    const presence = await phone.findPhoneStatus(roster.account, true);
    const status: Status = signedOut || !presence ? "signed_out" : !presence.isConnected ? presence.isAsleep ? "asleep" : "offline"
      : await phone.supportsDeviceSets(roster.account) ? "online" : "update_needed";
    const seen = presence?.lastSeenMs;
    return { device, name: presence?.deviceName ?? name, os: presence?.platform ?? "android", status, ...(seen == null ? {} : { last_seen: new Date(seen).toISOString() }) };
  }));
}

export type Devices = Awaited<ReturnType<typeof listDevices>>;

function lines(devices: Devices) {
  return devices.map(d => [d.device, d.name, d.os, d.status].join("\t")).join("\n");
}

export function deviceList(call: Call, cmd: unknown, devices: Devices) {
  const output = cmd === LIST_JSON ? JSON.stringify({ devices }) : lines(devices);
  return result(call, {
    content: [{ type: "text", text: output + "\n[exit 0]" }], isError: false,
    structuredContent: { exit_code: 0, output, truncated: false, output_path: null, devices },
  });
}

export function unavailableDevice(call: Call, devices: Devices, device: string | undefined, isSignedOut = false) {
  const found = devices.find(d => d.device === device);
  if (!isSignedOut && found && isWokenByPush(found)) return deviceError(call, UnansweredReason.WakeTimeout, `Nothing ran. ${buildOpenAdvice(found.device)}`);
  const reason = isSignedOut ? UnansweredReason.SignedOut : UnansweredReason.Offline;
  const advice = isSignedOut ? `Nothing ran. Ask the owner to connect ${device} again. ${OTHER_DEVICE}` : `Nothing ran. ${buildOpenAdvice(device ?? "it")}`;
  return deviceError(call, reason, advice, devices);
}

export function lostAnswer(call: Call, device: string) {
  return deviceError(call, UnansweredReason.Unknown, `This was sent to ${device}, but no answer came back. It may have run. Check Activity on ${device} before repeating it.`);
}

function isWokenByPush({ os, status }: Devices[number]): boolean {
  return status === "asleep" || (os === "ios" && status === "online");
}

function buildOpenAdvice(device: string): string {
  return `Ask the owner to open Receptor on ${device} or tap its notification, then ask ${device} again. ${OTHER_DEVICE}`;
}

function deviceError(call: Call, reason: UnansweredReason, advice: string, devices?: Devices) {
  const exit = UNANSWERED_EXITS[reason];
  const listing = devices === undefined ? {} : { output: lines(devices), devices };
  const text = [reason, ...devices === undefined ? [] : [lines(devices)], advice, `[exit ${exit}]`].join("\n");
  return toolError(call, text, { exit_code: exit, reason, advice, output: advice, ...listing });
}
