import { test } from "node:test";
import assert from "node:assert/strict";
import { SignatureCheck } from "../../src/hosted/billing-event.ts";
import { checkPaddleSignature, parsePaddleEvent, parsePaddleSignature } from "../../src/hosted/verifiers/paddle.ts";
import { buildAccountTag } from "../../src/hosted/billing-account.ts";
import { parsePriceTiers } from "../../src/hosted/plans.ts";
import { buildEventBody, CREATED_BODY, CREATED_SIGNATURE, MADE_UP_ACCOUNT_KEY, MADE_UP_ENDPOINT_SECRET, OWNER_ACCOUNT, OWNER_TAG, PRICE_IDS, SIGNED_AT_MS } from "../support/paddle-vector.ts";

const PRICE_TIERS = parsePriceTiers(PRICE_IDS);
const ACCOUNT = { accountId: OWNER_ACCOUNT, tag: OWNER_TAG };
const LEGACY_PRICE = "pri_01jd0000000000000000legacy";

function parse(body: string) {
  return parsePaddleEvent(body, PRICE_TIERS);
}

function headers(signature: string | null): Headers {
  return new Headers(signature === null ? {} : { "Paddle-Signature": signature });
}

function check(signature: string | null, body = CREATED_BODY, nowMs = SIGNED_AT_MS, secret = MADE_UP_ENDPOINT_SECRET): Promise<SignatureCheck> {
  return checkPaddleSignature(headers(signature), new TextEncoder().encode(body), secret, nowMs);
}

test("the fixed vector's signature is HMAC-SHA256 over the timestamp, a colon and the raw body", async () => {
  assert.equal(await check(CREATED_SIGNATURE), SignatureCheck.Valid);
});

test("the account tag in the fixed vector is made from the account id with the account key", async () => {
  assert.equal(await buildAccountTag(OWNER_ACCOUNT, MADE_UP_ACCOUNT_KEY), OWNER_TAG);
});

test("a changed body, another secret or a missing header is a bad signature", async () => {
  assert.equal(await check(CREATED_SIGNATURE, CREATED_BODY.replace("active", "paused")), SignatureCheck.Bad);
  assert.equal(await check(CREATED_SIGNATURE, CREATED_BODY + " "), SignatureCheck.Bad);
  assert.equal(await check(CREATED_SIGNATURE, CREATED_BODY, SIGNED_AT_MS, "another-secret"), SignatureCheck.Bad);
  assert.equal(await check(null), SignatureCheck.Bad);
  assert.equal(await check(CREATED_SIGNATURE.replace("ts=1794877323", "ts=1794877324")), SignatureCheck.Bad);
});

test("a signature more than five minutes from now either way is outside the tolerance", async () => {
  const fiveMinutesMs = 5 * 60_000;
  assert.equal(await check(CREATED_SIGNATURE, CREATED_BODY, SIGNED_AT_MS + fiveMinutesMs), SignatureCheck.Valid);
  assert.equal(await check(CREATED_SIGNATURE, CREATED_BODY, SIGNED_AT_MS - fiveMinutesMs), SignatureCheck.Valid);
  assert.equal(await check(CREATED_SIGNATURE, CREATED_BODY, SIGNED_AT_MS + fiveMinutesMs + 1), SignatureCheck.Expired);
  assert.equal(await check(CREATED_SIGNATURE, CREATED_BODY, SIGNED_AT_MS - fiveMinutesMs - 1), SignatureCheck.Expired);
});

test("any one of several h1 values may match, as during a secret rotation", async () => {
  const good = CREATED_SIGNATURE.split("h1=")[1];
  assert.equal(await check(`ts=1794877323;h1=${"0".repeat(64)};h1=${good}`), SignatureCheck.Valid);
});

test("the signature header is read only in its exact shape", () => {
  assert.deepEqual(parsePaddleSignature(` ts=1794877323 ; h1=${"a".repeat(64)}`), { timestampSeconds: 1_794_877_323, signatures: ["a".repeat(64)] });
  for (const header of ["", "ts=1", `h1=${"a".repeat(64)}`, `ts=abc;h1=${"a".repeat(64)}`, `ts=1;h1=${"A".repeat(64)}`, `ts=1;h1=${"a".repeat(63)}`,
    `ts=1;ts=2;h1=${"a".repeat(64)}`, `ts=01;h1=${"a".repeat(64)}`, `ts=-1;h1=${"a".repeat(64)}`, `ts=1;h1=${"a".repeat(64)};v2=${"b".repeat(64)}`,
    `ts=1;h1=${"a".repeat(64)};`, `ts=1;;h1=${"a".repeat(64)}`, `ts=1;h1=${"a".repeat(64)};h1`, `ts=1;H1=${"a".repeat(64)};h1=${"a".repeat(64)}`]) {
    assert.equal(parsePaddleSignature(header), null, header);
  }
});

test("the six subscription events map their status and price to a tier change for the account in custom data", () => {
  assert.deepEqual(parse(CREATED_BODY), {
    kind: "change",
    account: { accountId: OWNER_ACCOUNT, tag: OWNER_TAG },
    change: { subscriptionId: "sub_01jd0000000000000000000001", tier: "pro", eventId: "evt_01jd0000000000000000000001", changedAtMs: Date.UTC(2026, 10, 17, 1, 2, 3, 456) },
  });
  const expected: [string, string, string][] = [
    ["subscription.created", "active", "pro"], ["subscription.updated", "trialing", "pro"], ["subscription.past_due", "past_due", "pro"],
    ["subscription.paused", "paused", "free"], ["subscription.canceled", "canceled", "free"], ["subscription.resumed", "active", "pro"],
    ["subscription.updated", "canceled", "free"],
  ];
  for (const [type, status, tier] of expected) {
    const event = parse(buildEventBody({ type, status }));
    assert.equal(event.kind === "change" && event.change.tier, tier, `${type} ${status}`);
  }
});

test("each configured price, monthly or yearly, sets its own plan, and a subscription with prices from both plans gets the higher", () => {
  const expected: [string, string][] = [
    [PRICE_IDS.PADDLE_PLUS_MONTHLY_PRICE_ID, "plus"], [PRICE_IDS.PADDLE_PLUS_YEARLY_PRICE_ID, "plus"],
    [PRICE_IDS.PADDLE_PRO_MONTHLY_PRICE_ID, "pro"], [PRICE_IDS.PADDLE_PRO_YEARLY_PRICE_ID, "pro"],
  ];
  for (const [id, tier] of expected) {
    const event = parse(buildEventBody({ items: [{ price: { id }, quantity: 1 }] }));
    assert.equal(event.kind === "change" && event.change.tier, tier, id);
  }
  const both = parse(buildEventBody({ items: [{ price: { id: PRICE_IDS.PADDLE_PLUS_MONTHLY_PRICE_ID } }, { price: { id: PRICE_IDS.PADDLE_PRO_YEARLY_PRICE_ID } }] }));
  assert.equal(both.kind === "change" && both.change.tier, "pro");
  const withUnknown = parse(buildEventBody({ items: [{ price: { id: LEGACY_PRICE } }, { price: { id: PRICE_IDS.PADDLE_PLUS_YEARLY_PRICE_ID } }] }));
  assert.equal(withUnknown.kind === "change" && withUnknown.change.tier, "plus");
});

test("a paid status with no configured price changes nothing, and an ended one still ends the subscription whatever its price", () => {
  for (const items of [[{ price: { id: LEGACY_PRICE } }], []]) {
    assert.deepEqual(parse(buildEventBody({ status: "active", items })), { kind: "unknown-price", account: ACCOUNT }, JSON.stringify(items));
    const canceled = parse(buildEventBody({ type: "subscription.canceled", status: "canceled", items }));
    assert.equal(canceled.kind === "change" && canceled.change.tier, "free", JSON.stringify(items));
  }
});

test("with no price ids configured a paid event says so, and an ended one still applies", () => {
  const unset = { kind: "unset" } as const;
  assert.deepEqual(parsePaddleEvent(buildEventBody({ status: "active" }), unset), { kind: "prices-unset", account: ACCOUNT });
  const canceled = parsePaddleEvent(buildEventBody({ type: "subscription.canceled", status: "canceled" }), unset);
  assert.equal(canceled.kind === "change" && canceled.change.tier, "free");
});

test("the account is read before the price, so an untagged paid event has no account whatever its price", () => {
  for (const priceTiers of [PRICE_TIERS, { kind: "unset" } as const]) {
    const event = parsePaddleEvent(buildEventBody({ items: [{ price: { id: LEGACY_PRICE } }], customData: null }), priceTiers);
    assert.deepEqual(event, { kind: "no-account" }, priceTiers.kind);
  }
});

test("other events are ignored, before their body is read further", () => {
  for (const type of ["transaction.completed", "subscription.activated", "customer.updated", "subscription.imported"]) {
    assert.deepEqual(parse(buildEventBody({ type, status: "nonsense", customData: null })), { kind: "ignored" }, type);
  }
});

test("a subscription event with an unknown status, a bad time, a bad event id or a bad subscription id is unreadable", () => {
  for (const fields of [{ status: "gold" }, { status: "constructor" }, { occurredAt: "yesterday" }, { occurredAt: "2026-11-17" }, { eventId: "evt 1" }, { eventId: "" },
    { subscriptionId: undefined }, { subscriptionId: 5 }, { subscriptionId: "" }, { subscriptionId: "sub 1" },
    { items: undefined }, { items: {} }, { items: [{ price: null }] }, { items: [{ price: { id: 5 } }] }, { items: ["pri_01jd000000000000000000prom"] }]) {
    assert.deepEqual(parse(buildEventBody(fields)), { kind: "unreadable" }, JSON.stringify(fields));
  }
  for (const body of ["", "not json", "[]", "{}", `{"event_type":"subscription.created"}`, `{"event_type":"subscription.created","event_id":"e","occurred_at":"2026-11-17T01:02:03Z","data":[]}`]) {
    assert.deepEqual(parse(body), { kind: "unreadable" }, body);
  }
});

test("a subscription event whose custom data has no readable account has no account", () => {
  for (const customData of [null, {}, { receptor_account: OWNER_ACCOUNT }, { receptor_account: "user owner", receptor_account_tag: OWNER_TAG },
    { receptor_account: OWNER_ACCOUNT, receptor_account_tag: "short" }, { receptor_account: 5, receptor_account_tag: OWNER_TAG }]) {
    assert.deepEqual(parse(buildEventBody({ customData })), { kind: "no-account" }, JSON.stringify(customData));
  }
});
