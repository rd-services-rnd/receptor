import type { AgentSetDO } from "./agent-set.ts";
import type { Env } from "../env.ts";
import { result, toolError, type Call } from "./set-protocol.ts";

type Roster = NonNullable<ReturnType<AgentSetDO["roster"]>>;
const LIST = "receptor devices";
const LIST_JSON = LIST + " --json";
export const UNAVAILABLE = 69;

export const DEVICE_STATUSES = ["online", "asleep", "offline", "waiting_approval", "signed_out", "update_needed"] as const;
type Status = typeof DEVICE_STATUSES[number];

export function isDeviceList(name: unknown, cmd: unknown): boolean {
  return name === "exec" && (cmd === LIST || cmd === LIST_JSON);
}

export async function listDevices(env: Env, roster: Roster) {
  return Promise.all(roster.members.map(async ({ phoneId, name, device, signedOut }) => {
    const phone = env.PHONE.get(env.PHONE.idFromName(phoneId));
    const presence = await phone.findPhoneStatus(roster.account, true);
    const status: Status = signedOut || !presence ? "signed_out" : !presence.isConnected ? "offline"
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

export function unavailableDevice(call: Call, devices: Devices, signedOut = false) {
  const reason = signedOut ? "device-signed-out" : "device-offline";
  const output = lines(devices);
  return toolError(call, reason + "\n" + output + "\n[exit " + UNAVAILABLE + "]", { exit_code: UNAVAILABLE, reason, output, devices });
}
