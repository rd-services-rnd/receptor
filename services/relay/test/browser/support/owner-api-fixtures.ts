import {
  type ActivityEntry, type Agent, AgentState, type Overview, type Phone, type PhoneActivityReply, type PhoneConnection, type PhoneConnectionsReply, type PhoneHistoryReply, type PlansReply, type Usage,
} from "../../../src/api/owner-api.ts";
import { GatewayPurpose } from "../../../src/gateway/gateway-purpose.ts";
import { CallEnd, PhoneSocketEnd, TimeBand } from "../../../src/phone/connection-records.ts";
import { RelayRefusalKind } from "../../../src/phone/phone-status.ts";

const SECOND = 1_000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;
const SIGN_IN_LIFE = 30 * DAY;

export const NOW_MS = Date.UTC(2026, 11, 22, 3, 41, 0);
export const PIXEL = "a1b2c3d4e5f6";
export const TABLET = "b2c3d4e5f6a1";
export const IPHONE = "c3d4e5f6a1b2";
export const CLAUDE = "3f9a2b7c1d4e5f60718293a4b5c6d7e8";
export const CLAUDE_OLD = "81c4d0aa93be4f1f8f0d22c9e3b1a7f5";
export const CLAUDE_CODE = "a71e0c5bd2f94c0c9d6e1b3a5f7c8d90";
export const CHATGPT = "c0d9e8f7a6b54c3d2e1f0a9b8c7d6e5f";
export const CURSOR = "d4c3b2a1f0e94d8c7b6a5f4e3d2c1b0a";
export const UNFINISHED = "e5f6a7b8c9d04e1f2a3b4c5d6e7f8091";

const toSignInEnd = (lastUsedAtMs: number) => lastUsedAtMs + SIGN_IN_LIFE;

export function buildPhone(changes: Partial<Phone> = {}): Phone {
  return {
    id: PIXEL, name: "Pixel 9", platform: "android", isConnected: true, lastSeenAtMs: NOW_MS, appVersion: "0.3.1042", isOfferedToAgents: true, agentsToDrop: 0,
    refusals: { [RelayRefusalKind.NoAnswer]: { latestMs: NOW_MS - 26 * HOUR, count: 1 } }, ...changes,
  };
}

export const OFFLINE_TABLET = buildPhone({
  id: TABLET, name: "Galaxy Tab S9", isConnected: false, lastSeenAtMs: NOW_MS - 3 * HOUR - 12 * MINUTE, appVersion: "0.3.1039",
  refusals: { [RelayRefusalKind.Offline]: { latestMs: NOW_MS - 38 * MINUTE, count: 23 }, [RelayRefusalKind.EarlierInstall]: { latestMs: NOW_MS - 2 * DAY, count: 4 } },
});

export function buildAgent(changes: Partial<Agent> = {}): Agent {
  return {
    id: CLAUDE, appName: "Claude", appHost: "claude.ai", state: AgentState.SignedIn,
    signedInAtMs: NOW_MS - 6 * DAY, signInEndsAtMs: toSignInEnd(NOW_MS - 2 * MINUTE), lastUsedAtMs: NOW_MS - 2 * MINUTE, callsToday: 212,
    phones: [{ phoneId: PIXEL, device: "pixel-9", isSignedOut: false }, { phoneId: TABLET, device: "galaxy-tab-s9", isSignedOut: false }],
    signIns: [], endingPhoneIds: [], ...changes,
  };
}

const ON_PIXEL = [{ phoneId: PIXEL, device: "pixel-9", isSignedOut: false }];

const [EARLIER_SIGN_IN, LATER_SIGN_IN] = ["A".repeat(87), "B".repeat(87)];

export const SHARED_CLAUDE = buildAgent({
  signedInAtMs: NOW_MS - 3 * DAY,
  phones: [{ phoneId: PIXEL, device: "pixel-9", isSignedOut: false }, { phoneId: IPHONE, device: "iphone", isSignedOut: false }],
  signIns: [
    { id: EARLIER_SIGN_IN, signedInAtMs: NOW_MS - 9 * DAY, lastUsedAtMs: NOW_MS - 5 * HOUR, phoneIds: [PIXEL] },
    { id: LATER_SIGN_IN, signedInAtMs: NOW_MS - 3 * DAY, lastUsedAtMs: NOW_MS - 2 * MINUTE, phoneIds: [PIXEL, IPHONE] },
  ],
});

export const AGENTS: Agent[] = [
  buildAgent(),
  buildAgent({ id: CLAUDE_CODE, appName: "Claude Code", appHost: "localhost", lastUsedAtMs: NOW_MS - 47 * MINUTE, signedInAtMs: NOW_MS - 21 * DAY, signInEndsAtMs: toSignInEnd(NOW_MS - 47 * MINUTE), callsToday: 100, phones: ON_PIXEL }),
  buildAgent({ id: CHATGPT, appName: "ChatGPT", appHost: "chatgpt.com", lastUsedAtMs: NOW_MS - 28 * DAY, signedInAtMs: NOW_MS - 41 * DAY, signInEndsAtMs: toSignInEnd(NOW_MS - 28 * DAY), callsToday: 0, phones: ON_PIXEL }),
  buildAgent({
    id: CLAUDE_OLD, state: AgentState.SignedOut, lastUsedAtMs: NOW_MS - 9 * DAY, signedInAtMs: NOW_MS - 34 * DAY, signInEndsAtMs: null, callsToday: 0,
    phones: [{ phoneId: PIXEL, device: "pixel-9", isSignedOut: true }],
  }),
  buildAgent({ id: CURSOR, appName: "Cursor", appHost: "cursor.com", state: AgentState.SignedOut, lastUsedAtMs: null, signedInAtMs: NOW_MS - 20 * DAY, signInEndsAtMs: null, callsToday: 0, phones: [{ phoneId: TABLET, device: "tablet", isSignedOut: true }] }),
  buildAgent({ id: UNFINISHED, state: AgentState.SigningIn, lastUsedAtMs: null, signedInAtMs: null, signInEndsAtMs: null, callsToday: 0, phones: [] }),
];

export function buildUsage(changes: Partial<Usage> = {}): Usage {
  return {
    callsToday: 312, callsResetAtMs: Date.UTC(2026, 11, 23), bytesThisMonth: 412_000_000, bytesResetAtMs: Date.UTC(2027, 0, 1),
    limits: { callsPerDay: 500, bytesPerMonth: 1_000_000_000 }, planName: "Free", ...changes,
  };
}

export function buildOverview(changes: Partial<Overview> = {}): Overview {
  return {
    atMs: NOW_MS, accountLabel: "owner@example.com", receptorAddress: "https://mcp.receptor.localhost/mcp", canDeleteAccount: true, hasPlans: true, hasAgents: true, phonesMax: 10,
    phones: [buildPhone(), OFFLINE_TABLET], agents: AGENTS, usage: buildUsage(), ...changes,
  };
}

export function buildConnection(changes: Partial<PhoneConnection> = {}): PhoneConnection {
  return {
    ref: "k3f9q2", agentId: CLAUDE, name: "Claude", client: "claude.ai", mode: "autopilot", isPaused: false, createdMs: NOW_MS - 6 * DAY, signedInMs: NOW_MS - 6 * DAY, lastGoodCallMs: NOW_MS - 2 * MINUTE,
    lastRefusal: null, signIn: { state: "valid", reason: null, refreshExpiresMs: toSignInEnd(NOW_MS - 2 * MINUTE), lastRefreshMs: NOW_MS - 2 * MINUTE }, callsToday: 188, ...changes,
  };
}

export const CONNECTIONS: PhoneConnection[] = [
  buildConnection(),
  buildConnection({ ref: "a71mx0", agentId: CLAUDE_CODE, name: "Claude Code", client: "Laptop", mode: "trusted", isPaused: true, createdMs: NOW_MS - 21 * DAY, signedInMs: NOW_MS - 21 * DAY, lastGoodCallMs: NOW_MS - 47 * MINUTE, lastRefusal: { atMs: NOW_MS - 20 * MINUTE, reason: "agent_paused" }, callsToday: 100 }),
  buildConnection({ ref: "p0q8rd", agentId: CHATGPT, name: "ChatGPT", client: "chatgpt.com", mode: "read_only", createdMs: NOW_MS - 41 * DAY, signedInMs: NOW_MS - 41 * DAY, lastGoodCallMs: NOW_MS - 28 * DAY, signIn: { state: "ends_soon", reason: null, refreshExpiresMs: toSignInEnd(NOW_MS - 28 * DAY), lastRefreshMs: NOW_MS - 28 * DAY }, callsToday: 0 }),
  buildConnection({ ref: "z9y8x7", agentId: CLAUDE_OLD, mode: "careful", createdMs: NOW_MS - 34 * DAY, signedInMs: NOW_MS - 34 * DAY, lastGoodCallMs: NOW_MS - 9 * DAY, lastRefusal: { atMs: NOW_MS - 2 * HOUR, reason: "signed_out_reused" }, signIn: { state: "signed_out", reason: "signed_out_reused", refreshExpiresMs: null, lastRefreshMs: null }, callsToday: 0 }),
  buildConnection({ ref: "q7w6e5", agentId: null, name: "Codex", client: "Desktop", mode: "ask_me_first", createdMs: NOW_MS - 50 * DAY, signedInMs: NOW_MS - 50 * DAY, lastGoodCallMs: NOW_MS - 12 * DAY, signIn: { state: "valid", reason: null, refreshExpiresMs: toSignInEnd(NOW_MS - 12 * DAY), lastRefreshMs: NOW_MS - 12 * DAY }, callsToday: 0 }),
];

export const CONNECTIONS_READ: PhoneConnectionsReply = { kind: "read", atMs: NOW_MS - 12 * SECOND, connections: CONNECTIONS };

const ENTRY_KINDS: Pick<ActivityEntry, "connection" | "action" | "detail" | "outcome">[] = [
  { connection: "k3f9q2", action: "cmd", detail: JSON.stringify({ done: "Read 4 notifications", line: "receptor notif list --limit 4" }), outcome: "exit 0" },
  { connection: "k3f9q2", action: "sms.send", detail: "to Alex Chen +61400000000: Running ten minutes late, start without me.", outcome: "sent" },
  { connection: "owner", action: "agent.pause", detail: "Claude Code", outcome: "ok" },
  { connection: "a71mx0", action: "runtime.exec", detail: "python3 backup.py --all", outcome: "exit 1" },
  { connection: "a71mx0", action: "cmd", detail: JSON.stringify({ verb: "open Settings", line: "receptor app open com.android.settings", reason: "hidden", msg: "that app is hidden from agents" }), outcome: "exit 77" },
  { connection: "owner", action: "mode.set", detail: "Claude Code: Trusted", outcome: "ok" },
  { connection: "z9y8x7", action: "signin.ended", detail: "Its sign-in was used twice", outcome: "ok" },
  { connection: "g5h4j3", action: "loc.fix", detail: "Melbourne, within 20 m", outcome: "ok" },
  { connection: "system", action: "update.done", detail: "Receptor 0.3.1042", outcome: "ok" },
  { connection: "k3f9q2", action: "confirm", detail: "Open Example Bank?", outcome: "declined" },
  { connection: "k3f9q2", action: "hosted.future_action", detail: "", outcome: "half done" },
];

const NEWEST_SEQ = 500;
const FIRST_AGES_MINUTES = [2, 23, 25, 47, 61];
const REPEATED_KINDS = ENTRY_KINDS.filter(({ connection, action }) => connection === "k3f9q2" && action !== "hosted.future_action" || connection === "a71mx0");
const toEntryAgeMinutes = (age: number) => FIRST_AGES_MINUTES[age] ?? 61 + (age - FIRST_AGES_MINUTES.length + 1) * 37;

export function buildEntries(newestSeq: number, count: number): ActivityEntry[] {
  return Array.from({ length: count }, (_, at) => {
    const seq = newestSeq - at;
    const age = NEWEST_SEQ - seq;
    return { seq, ts: NOW_MS - toEntryAgeMinutes(age) * MINUTE, ...(ENTRY_KINDS[age] ?? REPEATED_KINDS[age % REPEATED_KINDS.length]) };
  });
}

export const ACTIVITY_NEWEST: PhoneActivityReply = { kind: "read", atMs: NOW_MS - 5 * SECOND, entries: buildEntries(NEWEST_SEQ, 50), hasMore: true };
export const ACTIVITY_OLDER: PhoneActivityReply = { kind: "read", atMs: NOW_MS, entries: buildEntries(NEWEST_SEQ - 50, 12), hasMore: false };

export const HISTORY: PhoneHistoryReply = {
  records: [
    { kind: "call", id: "r1", atMs: NOW_MS - 26 * HOUR, purpose: GatewayPurpose.DeviceSet, end: CallEnd.Timeout, isSent: true, isWoken: false, firstFrame: null, total: TimeBand.UnderFiveMinutes, phoneGap: TimeBand.UnderFiveMinutes, socketAge: TimeBand.UnderHour },
    { kind: "socket", atMs: NOW_MS - 25 * HOUR, openedAtMs: NOW_MS - 30 * HOUR, end: PhoneSocketEnd.Silent, closeCode: null, lasted: TimeBand.UnderDay },
    { kind: "socket", atMs: NOW_MS - 5 * HOUR, openedAtMs: NOW_MS - 25 * HOUR, end: PhoneSocketEnd.Lost, closeCode: 1006, lasted: TimeBand.UnderDay },
    { kind: "call", id: "r2", atMs: NOW_MS - 4 * HOUR, purpose: GatewayPurpose.FileLink, end: CallEnd.Offline, isSent: false, isWoken: false, firstFrame: null, total: TimeBand.UnderSecond, phoneGap: null, socketAge: null },
    { kind: "call", id: "r3", atMs: NOW_MS - 50 * MINUTE, purpose: GatewayPurpose.DeviceSet, end: CallEnd.Answered, isSent: true, isWoken: true, firstFrame: TimeBand.UnderMinute, total: TimeBand.UnderMinute, phoneGap: null, socketAge: TimeBand.UnderHour },
  ],
};

export const PLANS: PlansReply = {
  current: "free", taxNote: "Prices include tax.", portalUrl: null, checkout: null,
  offers: [
    { tier: "plus", name: "Plus", limits: { callsPerDay: 3_000, bytesPerMonth: 5_000_000_000 }, prices: [{ interval: "monthly", text: "US$3.99 a month", priceId: null }, { interval: "yearly", text: "US$39.99 a year", priceId: null }] },
    { tier: "pro", name: "Pro", limits: { callsPerDay: 20_000, bytesPerMonth: 25_000_000_000 }, prices: [{ interval: "monthly", text: "US$12.99 a month", priceId: null }, { interval: "yearly", text: "US$129.99 a year", priceId: null }] },
  ],
};

function toHexId(number: number): string {
  return (number * 2_654_435_761 % 4_294_967_296).toString(16).padStart(8, "0").repeat(4);
}

const MANY_CALLS_TODAY = [140, 90, 50, 25, 0, 7];

function buildManyTimes(at: number): Pick<Agent, "lastUsedAtMs" | "signedInAtMs" | "signInEndsAtMs" | "callsToday"> {
  const callsToday = MANY_CALLS_TODAY[at] ?? 0;
  const signedInAtMs = NOW_MS - (Math.floor(at / 2) + 2) * DAY;
  const lastUsedAtMs = at % 5 === 4 || at % 7 === 6 ? null : NOW_MS - (callsToday > 0 ? at * 35 * MINUTE : at * 7 * HOUR);
  return { lastUsedAtMs, signedInAtMs, signInEndsAtMs: at % 3 === 2 ? null : toSignInEnd(lastUsedAtMs ?? signedInAtMs), callsToday };
}

export function buildManyAgents(count: number): Agent[] {
  return Array.from({ length: count }, (_, at) => buildAgent({
    id: toHexId(at + 1), ...(at % 4 === 3 ? { appName: "Claude Code", appHost: "localhost" } : {}),
    state: at % 3 === 2 ? AgentState.SignedOut : AgentState.SignedIn,
    ...buildManyTimes(at),
    phones: [{ phoneId: at % 2 === 0 ? PIXEL : TABLET, device: at % 2 === 0 ? "pixel-9" : "galaxy-tab-s9", isSignedOut: at % 3 === 2 }],
  }));
}

export function buildManyPhones(count: number): Phone[] {
  const others = Array.from({ length: Math.max(0, count - 2) }, (_, at) => buildPhone({ id: toHexId(at + 101).slice(0, 12), name: at === 0 ? "The spare Pixel 7a that lives in the kitchen drawer by the door" : `Test phone ${at + 1}`, isConnected: at % 2 === 0, lastSeenAtMs: at === 3 ? null : NOW_MS - at * 9 * HOUR, ...(at === 3 ? { platform: null, appVersion: null } : {}), refusals: {} }));
  return [buildPhone(), OFFLINE_TABLET, ...others];
}
