import type { ActivityEntry, Overview, PhoneActivityReply, PhoneConnectionsReply } from "../../../src/api/owner-api.ts";
import { ApiPath } from "../../../src/api/owner-api.ts";
import { type DashboardSetup, reply } from "./dashboard-world.ts";
import { buildAgent, buildConnection, buildOverview, buildPhone, buildUsage, CHATGPT, CLAUDE, CLAUDE_CODE, IPHONE, NOW_MS, PIXEL } from "./owner-api-fixtures.ts";

const MINUTE = 60_000;
const DAY = 24 * 60 * MINUTE;
const REFS = { claude: "k3f9q2", chatGpt: "p0q8rd", claudeCode: "a71mx0" };

const BOTH_PHONES = [{ phoneId: IPHONE, device: "iphone", isSignedOut: false }, { phoneId: PIXEL, device: "android", isSignedOut: false }];

const OVERVIEW: Overview = buildOverview({
  accountLabel: "demo@example.com",
  phones: [
    buildPhone({ id: IPHONE, name: "iPhone", platform: "ios", appVersion: "0.1.0", refusals: {} }),
    buildPhone({ name: "Android", appVersion: "0.3.3161", refusals: {} }),
  ],
  agents: [
    buildAgent({ phones: BOTH_PHONES, callsToday: 24 }),
    buildAgent({ id: CHATGPT, appName: "ChatGPT", appHost: "chatgpt.com", lastUsedAtMs: NOW_MS - 18 * MINUTE, phones: BOTH_PHONES, callsToday: 9 }),
    buildAgent({ id: CLAUDE_CODE, appName: "Claude Code", appHost: "localhost", lastUsedAtMs: NOW_MS - 52 * MINUTE, phones: [BOTH_PHONES[1]], callsToday: 5 }),
  ],
  usage: buildUsage({ callsToday: 38, bytesThisMonth: 120_000_000 }),
});

const CONNECTIONS: PhoneConnectionsReply = {
  kind: "read", atMs: NOW_MS,
  connections: [
    buildConnection({ ref: REFS.claude, agentId: CLAUDE, mode: "careful", callsToday: 16 }),
    buildConnection({ ref: REFS.chatGpt, agentId: CHATGPT, name: "ChatGPT", client: "chatgpt.com", mode: "read_only", signedInMs: NOW_MS - 4 * DAY, lastGoodCallMs: NOW_MS - 18 * MINUTE, callsToday: 6 }),
    buildConnection({ ref: REFS.claudeCode, agentId: CLAUDE_CODE, name: "Claude Code", client: "Laptop", mode: "careful", signedInMs: NOW_MS - 9 * DAY, lastGoodCallMs: NOW_MS - 52 * MINUTE, callsToday: 5 }),
  ],
};

const toEntry = (minutesAgo: number, connection: string, done: string, line: string): Omit<ActivityEntry, "seq"> =>
  ({ ts: NOW_MS - minutesAgo * MINUTE, connection, action: "cmd", detail: JSON.stringify({ done, line }), outcome: "exit 0" });

const ENTRIES = [
  toEntry(2, REFS.claude, "Read calendar events", "receptor content query content://com.android.calendar/events"),
  toEntry(18, REFS.chatGpt, "Read calendar events", "receptor content query content://com.android.calendar/events"),
  toEntry(19, REFS.chatGpt, "Read daily steps totals from Health Connect", "receptor health daily steps"),
  toEntry(41, REFS.claude, "Checked what's playing", "receptor media status"),
  toEntry(52, REFS.claudeCode, "Read contacts", "receptor content query content://com.android.contacts/contacts"),
  toEntry(76, REFS.claude, "Took a photo", "receptor cam photo"),
];

const ACTIVITY: PhoneActivityReply = { kind: "read", atMs: NOW_MS, entries: ENTRIES.map((entry, at) => ({ ...entry, seq: ENTRIES.length - at })), hasMore: false };

const SETUP: DashboardSetup = { overview: OVERVIEW, answers: { [ApiPath.PhoneConnections]: reply(CONNECTIONS), [ApiPath.PhoneActivity]: reply(ACTIVITY) } };

export const SITE_PICTURES: { name: string; mobileHeight: number; setup: DashboardSetup }[] = [
  { name: "phones", mobileHeight: 560, setup: SETUP },
  { name: "agents", mobileHeight: 520, setup: { ...SETUP, path: `/phones/${PIXEL}` } },
  { name: "activity", mobileHeight: 760, setup: { ...SETUP, path: `/phones/${PIXEL}/activity` } },
  { name: "usage", mobileHeight: 530, setup: { ...SETUP, path: "/plan" } },
];
