import { test, mock } from "node:test";
import assert from "node:assert/strict";
import { fixture, OwnerDO } from "../support/durable-objects.ts";
import { namespace, worker } from "../support/gateway-world.ts";
import { buildEventBody, CREATED_BODY, CREATED_SIGNATURE, MADE_UP_ACCOUNT_KEY, MADE_UP_ENDPOINT_SECRET, OWNER_ACCOUNT, PRICE_IDS, SIGNED_AT_MS, signBody } from "../support/paddle-vector.ts";

const URL_PATH = "https://api.example.test/v1/billing/webhook/paddle";
const SECRETS = { PADDLE_WEBHOOK_SECRET: MADE_UP_ENDPOINT_SECRET, BILLING_ACCOUNT_KEY: MADE_UP_ACCOUNT_KEY };

function buildWorld(secrets: Record<string, string> = SECRETS, prices: Record<string, string> = PRICE_IDS) {
  const owners = new Map<string, ReturnType<typeof fixture>>();
  const env: Record<string, unknown> = { ZONE: "example.test", CONTROL_LABEL: "api", ...secrets, ...prices };
  env.OWNER = namespace((name) => { const f = fixture({}); owners.set(name, f); return new OwnerDO(f.ctx, env); });
  return { env, owners };
}

async function post(env: Record<string, unknown>, body: string | Uint8Array, signature: string | null, path = URL_PATH): Promise<Response> {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (signature !== null) headers["Paddle-Signature"] = signature;
  return worker.fetch(new Request(path, { method: "POST", headers, body }), env as never);
}

async function atSignedTime<T>(run: () => Promise<T>): Promise<T> {
  mock.timers.enable({ apis: ["Date"], now: SIGNED_AT_MS });
  try { return await run(); } finally { mock.timers.reset(); }
}

function captureWarnings(): { lines: string[]; restore: () => void } {
  const lines: string[] = [];
  const original = console.warn;
  console.warn = (...args: unknown[]) => { lines.push(args.map(String).join(" ")); };
  return { lines, restore: () => { console.warn = original; } };
}

const SUBSCRIPTION = "sub_01jd0000000000000000000001";

test("a signed subscription event sets that subscription's tier in the account's owner object, and only that", async () => {
  const { env, owners } = buildWorld();
  const res = await atSignedTime(() => post(env, CREATED_BODY, CREATED_SIGNATURE));
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { outcome: "applied" });
  assert.deepEqual([...owners.keys()], [OWNER_ACCOUNT]);
  assert.deepEqual([...owners.get(OWNER_ACCOUNT)!.rows], [["subscriptions", { changes: [{ subscriptionId: SUBSCRIPTION, tier: "pro", eventId: "evt_01jd0000000000000000000001", changedAtMs: Date.UTC(2026, 10, 17, 1, 2, 3, 456) }], droppedThroughMs: 0 }]]);
});

test("the signature is checked over the bytes Paddle sent, so bytes that don't survive decoding still verify", async () => {
  const { env, owners } = buildWorld();
  const [before, after] = CREATED_BODY.split("ntf_");
  const encoder = new TextEncoder();
  const body = new Uint8Array([...encoder.encode(`${before}ntf_`), 0xff, ...encoder.encode(after)]);
  const res = await atSignedTime(() => post(env, body, signBody(body)));
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { outcome: "applied" });
  assert.equal(owners.size, 1);
});

test("the same event delivered again inside the tolerance is a duplicate and changes nothing", async () => {
  const { env, owners } = buildWorld();
  await atSignedTime(() => post(env, CREATED_BODY, CREATED_SIGNATURE));
  const again = await atSignedTime(() => post(env, CREATED_BODY, CREATED_SIGNATURE));
  assert.equal(again.status, 200);
  assert.deepEqual(await again.json(), { outcome: "duplicate" });
  assert.equal(owners.get(OWNER_ACCOUNT)!.rows.get("subscriptions")!.changes[0].eventId, "evt_01jd0000000000000000000001");
});

test("an older cancel that arrives after a newer event is stale and leaves the newer tier", async () => {
  const { env, owners } = buildWorld();
  const newer = buildEventBody({ eventId: "evt_new", type: "subscription.resumed", occurredAt: "2026-11-17T02:00:00Z", status: "active" });
  const older = buildEventBody({ eventId: "evt_old", type: "subscription.canceled", occurredAt: "2026-11-17T01:00:00Z", status: "canceled" });
  await atSignedTime(() => post(env, newer, signBody(newer)));
  const res = await atSignedTime(() => post(env, older, signBody(older)));
  assert.deepEqual(await res.json(), { outcome: "stale" });
  assert.equal(owners.get(OWNER_ACCOUNT)!.rows.get("subscriptions")!.changes[0].tier, "pro");
});

test("a cancel for a second subscription leaves the account paid while the first is active", async () => {
  const { env, owners } = buildWorld();
  const second = buildEventBody({ eventId: "evt_second", type: "subscription.canceled", occurredAt: "2026-11-17T03:00:00Z", status: "canceled", subscriptionId: "sub_second" });
  await atSignedTime(() => post(env, CREATED_BODY, CREATED_SIGNATURE));
  const res = await atSignedTime(() => post(env, second, signBody(second)));
  assert.deepEqual(await res.json(), { outcome: "applied" });
  assert.deepEqual(owners.get(OWNER_ACCOUNT)!.rows.get("subscriptions")!.changes.map((entry: { subscriptionId: string; tier: string }) => [entry.subscriptionId, entry.tier]),
    [[SUBSCRIPTION, "pro"], ["sub_second", "free"]]);
});

test("a move from Plus to Pro on the same subscription moves the account to Pro", async () => {
  const { env, owners } = buildWorld();
  const plus = buildEventBody({ eventId: "evt_plus", type: "subscription.created", occurredAt: "2026-11-17T01:00:00Z", items: [{ price: { id: PRICE_IDS.PADDLE_PLUS_YEARLY_PRICE_ID } }] });
  const pro = buildEventBody({ eventId: "evt_pro", type: "subscription.updated", occurredAt: "2026-11-17T02:00:00Z", items: [{ price: { id: PRICE_IDS.PADDLE_PRO_MONTHLY_PRICE_ID } }] });
  await atSignedTime(() => post(env, plus, signBody(plus)));
  assert.equal(owners.get(OWNER_ACCOUNT)!.rows.get("subscriptions")!.changes[0].tier, "plus");
  const res = await atSignedTime(() => post(env, pro, signBody(pro)));
  assert.deepEqual(await res.json(), { outcome: "applied" });
  assert.deepEqual(owners.get(OWNER_ACCOUNT)!.rows.get("subscriptions")!.changes.map((entry: { tier: string }) => entry.tier), ["pro"]);
});

async function postWithWarnings(env: Record<string, unknown>, body: string, nowMs = SIGNED_AT_MS, signature = signBody(body)) {
  const warnings = captureWarnings();
  mock.timers.enable({ apis: ["Date"], now: nowMs });
  try {
    const res = await post(env, body, signature);
    return { status: res.status, body: await res.json(), lines: warnings.lines };
  } finally {
    mock.timers.reset();
    warnings.restore();
  }
}

test("a paid event for a price that isn't one of the configured four gets 200, changes nothing and leaves one stable line", async () => {
  const { env, owners } = buildWorld();
  const answer = await postWithWarnings(env, buildEventBody({ items: [{ price: { id: "pri_01jd0000000000000000legacy" } }] }));
  assert.deepEqual(answer, { status: 200, body: { outcome: "ignored" }, lines: ["Tier webhook ignored: unknown price"] });
  assert.equal(owners.size, 0);
});

test("with no price ids configured a paid event gets 503 so Paddle sends it again, and a cancel still applies", async () => {
  const { env, owners } = buildWorld(SECRETS, {});
  const answer = await postWithWarnings(env, CREATED_BODY);
  assert.deepEqual(answer, { status: 503, body: { error: "prices_unset" }, lines: ["Tier webhook refused: prices not set"] });
  assert.equal(owners.size, 0);
  const canceled = await postWithWarnings(env, buildEventBody({ type: "subscription.canceled", status: "canceled" }));
  assert.deepEqual(canceled.body, { outcome: "applied" });
  assert.equal(owners.get(OWNER_ACCOUNT)!.rows.get("subscriptions")!.changes[0].tier, "free");
});

test("a paid event with a wrong account is refused 403 whether or not its price is configured", async () => {
  const forgedAccount = { receptor_account: "user_victim", receptor_account_tag: "0".repeat(64) };
  for (const [prices, items] of [[PRICE_IDS, [{ price: { id: "pri_01jd0000000000000000legacy" } }]], [{}, undefined]] as const) {
    const { env, owners } = buildWorld(SECRETS, prices);
    const answer = await postWithWarnings(env, buildEventBody({ customData: forgedAccount, ...(items && { items }) }));
    assert.deepEqual(answer, { status: 403, body: { error: "wrong_account" }, lines: ["Tier webhook refused: wrong account"] });
    assert.equal(owners.size, 0);
  }
});

test("an unknown event type gets 200 and changes nothing", async () => {
  const { env, owners } = buildWorld();
  const body = buildEventBody({ type: "transaction.completed" });
  const res = await atSignedTime(() => post(env, body, signBody(body)));
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { outcome: "ignored" });
  assert.equal(owners.size, 0);
});

test("a bad signature, a replay outside the tolerance and a wrong account are refused before any owner object, with one stable line each", async () => {
  const forged = buildEventBody({ customData: { receptor_account: "user_victim", receptor_account_tag: "0".repeat(64) } });
  const untagged = buildEventBody({ customData: { receptor_account: "user_victim" } });
  const cases: [string, string | null, number, string, string, number][] = [
    [CREATED_BODY, null, SIGNED_AT_MS, "bad_signature", "Tier webhook refused: bad signature", 401],
    [CREATED_BODY, signBody(CREATED_BODY, 1_794_877_323, "another-secret"), SIGNED_AT_MS, "bad_signature", "Tier webhook refused: bad signature", 401],
    [CREATED_BODY.replace("user_owner1", "user_owner2"), CREATED_SIGNATURE, SIGNED_AT_MS, "bad_signature", "Tier webhook refused: bad signature", 401],
    [CREATED_BODY, CREATED_SIGNATURE, SIGNED_AT_MS + 6 * 60_000, "stale_signature", "Tier webhook refused: outside the time tolerance", 401],
    [forged, signBody(forged), SIGNED_AT_MS, "wrong_account", "Tier webhook refused: wrong account", 403],
    [untagged, signBody(untagged), SIGNED_AT_MS, "wrong_account", "Tier webhook refused: wrong account", 403],
    ["{not json", signBody("{not json"), SIGNED_AT_MS, "unreadable_event", "Tier webhook refused: unreadable event", 400],
  ];
  for (const [body, signature, nowMs, error, line, status] of cases) {
    const { env, owners } = buildWorld();
    const answer = await postWithWarnings(env, body, nowMs, signature);
    assert.equal(answer.status, status, error);
    assert.deepEqual(answer.body, { error });
    assert.equal(owners.size, 0, error);
    assert.equal(answer.lines.at(-1), line, error);
    assert.ok(answer.lines.every((l) => !l.includes(OWNER_ACCOUNT) && !l.includes("user_victim") && !l.includes("evt_")), error);
  }
});

test("without both the provider's secret and the account key the route is absent, exactly as before", async () => {
  for (const secrets of [{}, { PADDLE_WEBHOOK_SECRET: MADE_UP_ENDPOINT_SECRET }, { BILLING_ACCOUNT_KEY: MADE_UP_ACCOUNT_KEY }, { PADDLE_WEBHOOK_SECRET: "", BILLING_ACCOUNT_KEY: MADE_UP_ACCOUNT_KEY }]) {
    const { env, owners } = buildWorld(secrets);
    const res = await atSignedTime(() => post(env, CREATED_BODY, CREATED_SIGNATURE));
    assert.equal(res.status, 404, JSON.stringify(secrets));
    assert.equal(await res.text(), "Not found");
    assert.equal(owners.size, 0);
  }
});

test("only POST to a known provider on the control host reaches a verifier", async () => {
  const { env, owners } = buildWorld();
  for (const path of ["https://api.example.test/v1/billing/webhook/stripe", "https://api.example.test/v1/billing/webhook/", "https://api.example.test/v1/billing/webhook/paddle/",
    "https://api.example.test/v1/billing/webhook/constructor", "https://mcp.example.test/v1/billing/webhook/paddle"]) {
    const res = await atSignedTime(() => post(env, CREATED_BODY, CREATED_SIGNATURE, path));
    assert.equal(res.status, 404, path);
  }
  const get = await worker.fetch(new Request(URL_PATH), env as never);
  assert.equal(get.status, 404);
  assert.equal(owners.size, 0);
});
