import { mock, test } from "node:test";
import { enablePhoneUpgrades, PhoneSocket } from "../support/phone-upgrades.ts";
import assert from "node:assert/strict";
import type { Env } from "../../src/env.ts";
import { fixture, OwnerDO, PhoneDO } from "../support/durable-objects.ts";
import { admitToolCall } from "../../src/sets/set-limits.ts";
import { FAIR_USE, FILE_LINK_REQUESTS_PER_DAY } from "../../src/usage/limits.ts";
import { toDayKey, toFileLinkDayKey, toMonthKey } from "../../src/usage/meter.ts";
import { buildOverLimitText, OverLimit } from "../../src/gateway/retry-reply.ts";

const KIB = 1024;
const ACCOUNT = "user_owner1";
const PHONE = "0123456789ab";

enablePhoneUpgrades();

function requestId(n: number): string {
  return String(n).padStart(32, "0");
}

function buildPhone(seed: Record<string, unknown> = {}, clock = { nowMs: Date.now() }, config: Record<string, unknown> = {}) {
  const ownerRows = fixture(seed);
  const env: Record<string, unknown> = { ...config };
  const owner = new OwnerDO(ownerRows.ctx, env);
  env.OWNER = { idFromName: (name: string) => name, get: () => owner };
  const phone = new PhoneSocket<string>();
  const phoneRows = fixture({ id: PHONE, owner: ACCOUNT, auth: { secretHash: "x", host: "h", created: 1 } }, [phone]);
  const object = new PhoneDO(phoneRows.ctx, env as never, () => clock.nowMs);
  env.PHONE = { idFromName: (name: string) => name, get: () => object };
  env.AGENT_SET = { idFromName: (name: string) => name, get: () => ({ recordCall: () => {} }) };
  return { env: env as unknown as Env, owner, ownerRows, phone, phoneRows, object, clock };
}

type World = ReturnType<typeof buildPhone>;

async function open(world: World, n: number, purpose = ""): Promise<{ status: number; headers: Headers; socket?: PhoneSocket }> {
  const query = purpose === "" ? "" : `&purpose=${purpose}`;
  const res = await world.object.fetch(new Request(`https://phone/gateway?id=${requestId(n)}${query}`, { headers: { Upgrade: "websocket" } })) as unknown as { status: number; headers: Headers };
  const socket = (world.phoneRows.ctx.getWebSockets(`gateway-request:${requestId(n)}`) as PhoneSocket<string>[])[0];
  if (socket) await world.object.webSocketMessage(socket as unknown as WebSocket, JSON.stringify({ t: "req", id: requestId(n), method: "POST", path: "/mcp", headers: {}, body: "{}" }));
  return { ...res, status: res.status, headers: res.headers, socket };
}

interface CallOutcome { isAdmitted: boolean; text: string; retryAfterSeconds: number; socket?: PhoneSocket }

async function call(world: World, n: number): Promise<CallOutcome> {
  mock.method(Date, "now", () => world.clock.nowMs);
  const admission = await admitToolCall(world.env, { account: ACCOUNT, agentId: "agent", phoneId: PHONE }, { id: n, modern: false }).finally(() => mock.restoreAll());
  if (admission.kind === "refused") {
    const { result } = JSON.parse(await admission.reply.text()) as { result: { content: { text: string }[]; structuredContent: { reason: string; retry_after_s: number } } };
    assert.equal(result.structuredContent.reason, "over_limit");
    return { isAdmitted: false, text: result.content[0].text, retryAfterSeconds: result.structuredContent.retry_after_s };
  }
  const { status, socket } = await open(world, n);
  assert.equal(status, 101);
  return { isAdmitted: true, text: "", retryAfterSeconds: 0, socket };
}

const isCallAdmitted = async (world: World, n: number) => (await call(world, n)).isAdmitted;

async function reply(world: World, n: number, frame: Record<string, unknown>): Promise<void> {
  await world.object.webSocketMessage(world.phone as unknown as WebSocket, JSON.stringify({ id: requestId(n), ...frame }));
}

function readOverLimitBody(limit: OverLimit, refused: { headers: Headers }): string {
  const retryAfterSeconds = Number(refused.headers.get("retry-after"));
  assert.ok(retryAfterSeconds > 0);
  return buildOverLimitText(limit, retryAfterSeconds) + "\n";
}

const FULL_DAY = { requests: FAIR_USE.requestsPerDay, bytes: 0, durationMs: 0 };

const limitLines = (world: World) => world.phone.sent.map((s) => JSON.parse(s)).filter((m) => m.t === "limit");

test("a call is counted against the account when it is admitted, so parallel calls can't pass the daily limit", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: { requests: FAIR_USE.requestsPerDay - 2, bytes: 0, durationMs: 0 } });
  const limits = await Promise.all([0, 1, 2].map(() => world.owner.admitToolCall(Date.now())));
  assert.deepEqual(limits.map(({ state }) => state.kind), ["within", "within", "over"]);
  assert.equal(world.owner.listUsage(Date.now()).day.requests, FAIR_USE.requestsPerDay);
});

test("what reaches a phone besides a tool call is never counted, and a used-up day doesn't stop it", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: FULL_DAY });
  for (const [n, purpose] of ["narrow", "device-set", "owner-read", "anything"].entries()) assert.equal((await open(world, n, purpose)).status, 101, purpose);
  assert.equal(world.owner.listUsage(Date.now()).day.requests, FAIR_USE.requestsPerDay);
  assert.equal(await isCallAdmitted(world, 9), false);
});

test("the day's last call is not cut when its answer is long", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: { ...FULL_DAY, requests: FAIR_USE.requestsPerDay - 1 } });
  const { socket } = await call(world, 0);
  await reply(world, 0, { t: "head", status: 200, headers: { "content-type": "text/event-stream" } });
  for (let i = 0; i < 4; i++) await reply(world, 0, { t: "chunk", data: "x".repeat(32 * KIB) });
  await reply(world, 0, { t: "end" });
  assert.deepEqual(socket!.closed, []);
  assert.ok(!world.phone.sent.some((s) => JSON.parse(s).t === "cancel"));
  assert.equal(await isCallAdmitted(world, 1), false);
});

test("a refused call says when to try again, is recorded on its phone, and tells the phone once, in one usage line", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: FULL_DAY });
  const refused = [await call(world, 0), await call(world, 1), await call(world, 2)];
  assert.deepEqual(refused.map(({ isAdmitted }) => isAdmitted), [false, false, false]);
  assert.ok(refused[0].retryAfterSeconds > 0);
  const lines = limitLines(world);
  assert.equal(lines.length, 1);
  assert.deepEqual(Object.keys(lines[0]).sort(), ["allowed", "limit", "resetsInSeconds", "t", "used"]);
  assert.equal(lines[0].limit, "requests-per-day");
  assert.equal((world.phoneRows.rows.get("relayRefusals") as Record<string, { count: number }>).over_limit.count, 3);
  assert.deepEqual((await world.object.listConnectionRecords(ACCOUNT)).map((record) => record.end), ["over_limit", "over_limit", "over_limit"]);
});

test("a refused call leaves a phone on another account alone", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: FULL_DAY });
  await world.object.recordOverLimitCall("user_other");
  assert.deepEqual(limitLines(world), []);
  assert.equal(world.phoneRows.rows.has("relayRefusals"), false);
});

test("a usage line the phone couldn't take is sent again at the next refusal", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: FULL_DAY });
  world.phone.send = () => { throw new Error("socket gone"); };
  await call(world, 0);
  world.phone.send = (text: string) => { world.phone.sent.push(text); };
  await call(world, 1);
  assert.equal(limitLines(world).length, 1);
});

test("a stream that runs past the monthly data limit is cut as its bytes cross, and the next request is refused", async () => {
  const world = buildPhone({ [toMonthKey(Date.now())]: { requests: 1, bytes: FAIR_USE.bytesPerMonth - 10 * KIB, durationMs: 0 } });
  const { status, socket } = await open(world, 0);
  assert.equal(status, 101);
  await reply(world, 0, { t: "head", status: 200, headers: { "content-type": "text/event-stream" } });
  for (let i = 0; i < 4; i++) await reply(world, 0, { t: "chunk", data: "x".repeat(32 * KIB) });
  assert.equal(socket!.closed.length, 1);
  assert.ok(world.owner.listUsage(Date.now()).month.bytes >= FAIR_USE.bytesPerMonth);
  assert.ok(world.phone.sent.some((s) => JSON.parse(s).t === "cancel"));
  assert.equal(limitLines(world).length, 1);
  assert.equal((await open(world, 1)).status, 429);
});

test("a stream that spans a UTC month end is billed to each month for the bytes that crossed in it", async () => {
  const clock = { nowMs: Date.UTC(2026, 10, 30, 23, 59, 59) };
  const world = buildPhone({}, clock);
  await call(world, 0);
  await reply(world, 0, { t: "head", status: 200, headers: {} });
  await reply(world, 0, { t: "chunk", data: "a".repeat(1_000) });
  clock.nowMs = Date.UTC(2026, 11, 1, 0, 0, 1);
  await reply(world, 0, { t: "chunk", data: "b".repeat(2_000) });
  await reply(world, 0, { t: "end" });
  const november = world.owner.listUsage(Date.UTC(2026, 10, 30)).month;
  const december = world.owner.listUsage(clock.nowMs).month;
  assert.equal(november.requests, 1);
  assert.equal(december.requests, 0);
  assert.ok(november.bytes > 1_000 && november.bytes < 2_000);
  assert.ok(december.bytes > 2_000 && december.bytes < 3_000);
});

const PAID_LIMITS = { PLUS_REQUESTS_PER_DAY: "3000", PLUS_BYTES_PER_MONTH: "5000000000", PRO_REQUESTS_PER_DAY: "20000", PRO_BYTES_PER_MONTH: "25000000000" };
const subscribedTo = (tier: string) => ({ changes: [{ subscriptionId: "sub_1", tier, eventId: "evt_1", changedAtMs: 1 }], droppedThroughMs: 0 });
const PAID = subscribedTo("pro");
const DAILY_LIMIT_BY_STORED_TIER: [string, number][] = [["plus", 3_000], ["pro", 20_000]];

test("a paid account is refused at its plan's limit, and the line names that limit", async () => {
  for (const [tier, allowed] of DAILY_LIMIT_BY_STORED_TIER) {
    const below = buildPhone({ [toDayKey(Date.now())]: { ...FULL_DAY, requests: allowed - 1 }, subscriptions: subscribedTo(tier) }, undefined, PAID_LIMITS);
    assert.equal(await isCallAdmitted(below, 0), true, tier);
    const world = buildPhone({ [toDayKey(Date.now())]: { ...FULL_DAY, requests: allowed }, subscriptions: subscribedTo(tier) }, undefined, PAID_LIMITS);
    assert.equal(await isCallAdmitted(world, 0), false, tier);
    assert.equal(limitLines(world)[0].allowed, allowed, tier);
  }
});

test("over a limit, the agent's reply sends a Free or Plus account to the pricing page and a Pro account nowhere, and the phone's line names no plan or price", async () => {
  const nowMs = Date.UTC(2026, 10, 16, 21, 0, 0);
  const DAILY = "Daily limit reached. Try again in about 3 hours.";
  const MONTHLY = "Monthly data limit reached. Try again in about 14 days.";
  const PRICING = " More at receptor.sh/pricing";
  const subscriptionsByTier = { free: undefined, plus: subscribedTo("plus"), pro: subscribedTo("pro") };
  const endings = { free: PRICING, plus: PRICING, pro: "" };
  const usedUp = [[toDayKey(nowMs), { requests: 20_000, bytes: 0, durationMs: 0 }, DAILY], [toMonthKey(nowMs), { requests: 1, bytes: 25_000_000_000, durationMs: 0 }, MONTHLY]] as const;
  for (const [key, usage, sentence] of usedUp) {
    for (const tier of Object.keys(endings) as (keyof typeof endings)[]) {
      const world = buildPhone({ [key]: usage, subscriptions: subscriptionsByTier[tier] }, { nowMs }, PAID_LIMITS);
      const refused = await call(world, 0);
      assert.equal(refused.isAdmitted, false, tier);
      assert.equal(refused.text, sentence + endings[tier], tier);
      assert.deepEqual(Object.keys(limitLines(world)[0]).sort(), ["allowed", "limit", "resetsInSeconds", "t", "used"], tier);
      assert.doesNotMatch(world.phone.sent.join(""), /free|plus|\bpro\b|paid|pricing/i, tier);
    }
  }
});

test("a paid account keeps the free limits while the paid limits are not set", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: FULL_DAY, subscriptions: PAID });
  assert.equal(await isCallAdmitted(world, 0), false);
});

test("a free account is refused at the free limit even when paid limits are set, in the words with the pricing address", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: FULL_DAY }, undefined, PAID_LIMITS);
  const refused = await call(world, 0);
  assert.equal(refused.isAdmitted, false);
  assert.equal(refused.text, buildOverLimitText(OverLimit.Upgradable, refused.retryAfterSeconds));
});

const FILE_LINK = "file-link";
const FILE_LINKS_TODAY = (count: number) => ({ [toFileLinkDayKey(Date.now())]: count });
const fileLinksCounted = (world: World, nowMs = Date.now()) => world.ownerRows.rows.get(toFileLinkDayKey(nowMs));

async function openAnswered(world: World, n: number, status: number): Promise<number> {
  const { status: opened } = await open(world, n, FILE_LINK);
  if (opened === 101) await reply(world, n, { t: "head", status, headers: {} });
  return opened;
}

test("a file link is counted when the phone's head arrives, as a file link and never as one of the agent's requests", async () => {
  const world = buildPhone();
  for (let n = 0; n < 3; n++) assert.equal((await open(world, n, FILE_LINK)).status, 101);
  assert.equal(fileLinksCounted(world), undefined);
  for (let n = 0; n < 3; n++) await reply(world, n, { t: "head", status: 200, headers: {} });
  assert.equal(fileLinksCounted(world), 3);
  assert.equal(world.owner.listUsage(Date.now()).day.requests, 0);
  assert.equal(await isCallAdmitted(world, 3), true);
  assert.equal(world.owner.listUsage(Date.now()).day.requests, 1);
  assert.equal(fileLinksCounted(world), 3);
});

test("a file link the phone answers 404 is not counted, and one it answers with any other status is", async () => {
  const world = buildPhone();
  await openAnswered(world, 0, 404);
  assert.equal(fileLinksCounted(world), undefined);
  for (const [n, status] of [200, 413, 500, 503].entries()) {
    await openAnswered(world, n + 1, status);
    assert.equal(fileLinksCounted(world), n + 1, `after a ${status}`);
  }
});

test("a file link is counted once, however many heads the phone sends, and a head that comes after a 404 counts nothing", async () => {
  const world = buildPhone();
  await openAnswered(world, 0, 200);
  await reply(world, 0, { t: "head", status: 200, headers: {} });
  assert.equal(fileLinksCounted(world), 1);
  await openAnswered(world, 1, 404);
  await reply(world, 1, { t: "head", status: 200, headers: {} });
  assert.equal(fileLinksCounted(world), 1);
});

test("an agent's request is not counted as a file link when its head arrives", async () => {
  const world = buildPhone();
  await open(world, 0);
  await reply(world, 0, { t: "head", status: 200, headers: {} });
  assert.equal(fileLinksCounted(world), undefined);
});

test("the 501st answered file link of a UTC day is refused with Retry-After in the file-link words, and the agent is still let in", async () => {
  const world = buildPhone(FILE_LINKS_TODAY(FILE_LINK_REQUESTS_PER_DAY - 1));
  assert.equal(await openAnswered(world, 0, 200), 101);
  assert.equal(fileLinksCounted(world), FILE_LINK_REQUESTS_PER_DAY);
  const refused = await open(world, 1, FILE_LINK) as unknown as { status: number; headers: Headers; body: string };
  assert.equal(refused.status, 429);
  assert.equal(refused.body, readOverLimitBody(OverLimit.FileLinks, refused));
  assert.equal(fileLinksCounted(world), FILE_LINK_REQUESTS_PER_DAY);
  assert.equal(await isCallAdmitted(world, 2), true);
  assert.equal(world.owner.listUsage(Date.now()).day.requests, 1);
  assert.deepEqual(limitLines(world), []);
});

test("file links already in flight when the limit is reached still finish and are counted", async () => {
  const world = buildPhone(FILE_LINKS_TODAY(FILE_LINK_REQUESTS_PER_DAY - 1));
  const statuses = [];
  for (let n = 0; n < 3; n++) statuses.push((await open(world, n, FILE_LINK)).status);
  assert.deepEqual(statuses, [101, 101, 101]);
  for (let n = 0; n < 3; n++) await reply(world, n, { t: "head", status: 200, headers: {} });
  assert.equal(fileLinksCounted(world), FILE_LINK_REQUESTS_PER_DAY + 2);
  assert.equal((await open(world, 3, FILE_LINK)).status, 429);
});

test("the file-link limit is 500 on a paid account too, and the next UTC day starts again", async () => {
  const clock = { nowMs: Date.UTC(2026, 10, 16, 23, 0, 0) };
  const world = buildPhone({ ...FILE_LINKS_TODAY(0), [toFileLinkDayKey(clock.nowMs)]: FILE_LINK_REQUESTS_PER_DAY, subscriptions: PAID }, clock, PAID_LIMITS);
  assert.equal((await open(world, 0, FILE_LINK)).status, 429);
  clock.nowMs = Date.UTC(2026, 10, 17, 0, 0, 1);
  assert.equal(await openAnswered(world, 1, 200), 101);
  assert.equal(fileLinksCounted(world, clock.nowMs), 1);
});

test("an agent over its daily request limit doesn't stop file links, and doesn't cut one already streaming", async () => {
  const world = buildPhone({ [toDayKey(Date.now())]: FULL_DAY });
  assert.equal(await isCallAdmitted(world, 0), false);
  const { status, socket } = await open(world, 1, FILE_LINK);
  assert.equal(status, 101);
  await reply(world, 1, { t: "head", status: 200, headers: { "content-type": "application/octet-stream" } });
  for (let i = 0; i < 4; i++) await reply(world, 1, { t: "chunk", data: "x".repeat(32 * KIB) });
  await reply(world, 1, { t: "end" });
  assert.deepEqual(socket!.closed, []);
  assert.ok(!world.phone.sent.some((s) => JSON.parse(s).t === "cancel"));
});

test("file bytes count towards the month's data, and a file link over the monthly limit is refused in the fair-use words", async () => {
  const world = buildPhone();
  const { socket } = await open(world, 0, FILE_LINK);
  await reply(world, 0, { t: "head", status: 200, headers: {} });
  await reply(world, 0, { t: "chunk", data: "x".repeat(70 * KIB) });
  await reply(world, 0, { t: "end" });
  assert.ok(socket);
  const used = world.owner.listUsage(Date.now());
  assert.ok(used.month.bytes >= 70 * KIB);
  assert.equal(used.month.requests, 0);

  const full = buildPhone({ [toMonthKey(Date.now())]: { requests: 1, bytes: FAIR_USE.bytesPerMonth, durationMs: 0 } });
  const refused = await open(full, 0, FILE_LINK) as unknown as { status: number; headers: Headers; body: string };
  assert.equal(refused.status, 429);
  assert.equal(refused.body, readOverLimitBody(OverLimit.UpgradableData, refused));
  assert.equal(full.ownerRows.rows.get(toFileLinkDayKey(Date.now())), undefined);
});

test("a file stream that runs past the monthly data limit is cut as its bytes cross", async () => {
  const world = buildPhone({ [toMonthKey(Date.now())]: { requests: 1, bytes: FAIR_USE.bytesPerMonth - 10 * KIB, durationMs: 0 } });
  const { status, socket } = await open(world, 0, FILE_LINK);
  assert.equal(status, 101);
  await reply(world, 0, { t: "head", status: 200, headers: {} });
  for (let i = 0; i < 4; i++) await reply(world, 0, { t: "chunk", data: "x".repeat(32 * KIB) });
  assert.equal(socket!.closed.length, 1);
  assert.ok(world.phone.sent.some((s) => JSON.parse(s).t === "cancel"));
});
