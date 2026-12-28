import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture, OwnerDO } from "../support/durable-objects.ts";
import { FAIR_USE } from "../../src/usage/limits.ts";
import { findTierLimits, isEveryPaidLimitSet, parsePaidLimits, Tier } from "../../src/usage/tier.ts";
import { buildTierChange, decideSubscriptions, decideTierChange, NO_SUBSCRIPTIONS, parseStoredSubscriptions, SUBSCRIPTIONS_MAX, type TierChange, TierChangeOutcome,
  toAccountTier } from "../../src/hosted/tier-change.ts";

const PAID_LIMITS = { PLUS_REQUESTS_PER_DAY: "3000", PLUS_BYTES_PER_MONTH: "5000000000", PRO_REQUESTS_PER_DAY: "20000", PRO_BYTES_PER_MONTH: "25000000000" };
const PLUS = { requestsPerDay: 3_000, bytesPerMonth: 5_000_000_000 };
const PRO = { requestsPerDay: 20_000, bytesPerMonth: 25_000_000_000 };

const SUB_A = "sub_a";
const SUB_B = "sub_b";

function change(tier: Tier, eventId: string, changedAtMs: number, subscriptionId = SUB_A): TierChange {
  return buildTierChange(subscriptionId, tier, eventId, changedAtMs)!;
}

function held(changes: TierChange[], droppedThroughMs = 0) {
  return { changes, droppedThroughMs };
}

function buildOwner(initial: Record<string, unknown> = {}) {
  const rows = fixture(initial);
  return { rows, owner: new OwnerDO(rows.ctx, {} as never) };
}

test("each paid plan's limits come from its own config and must be whole numbers above the free ones", () => {
  assert.deepEqual(parsePaidLimits(Tier.Plus, PAID_LIMITS), { kind: "set", limits: PLUS });
  assert.deepEqual(parsePaidLimits(Tier.Pro, PAID_LIMITS), { kind: "set", limits: PRO });
  assert.deepEqual(parsePaidLimits(Tier.Plus, {}), { kind: "unset" });
  assert.deepEqual(parsePaidLimits(Tier.Pro, { PRO_REQUESTS_PER_DAY: "20000" }), { kind: "unset" });
  for (const unreadable of [{ PLUS_REQUESTS_PER_DAY: "2e4" }, { PLUS_REQUESTS_PER_DAY: "-5" }, { PLUS_REQUESTS_PER_DAY: "500" }, { PLUS_BYTES_PER_MONTH: "1000000000" },
    { PLUS_BYTES_PER_MONTH: "99999999999999999" }, { PLUS_REQUESTS_PER_DAY: " 3000" }]) {
    assert.deepEqual(parsePaidLimits(Tier.Plus, { ...PAID_LIMITS, ...unreadable }), { kind: "unset" }, JSON.stringify(unreadable));
    assert.deepEqual(parsePaidLimits(Tier.Pro, { ...PAID_LIMITS, ...unreadable }), { kind: "set", limits: PRO }, JSON.stringify(unreadable));
  }
  assert.equal(isEveryPaidLimitSet(PAID_LIMITS), true);
  assert.equal(isEveryPaidLimitSet({ ...PAID_LIMITS, PRO_BYTES_PER_MONTH: undefined }), false);
});

test("a free account always has the free limits, and a paid one has its plan's limits once they are set and the free limits until then", () => {
  assert.deepEqual(findTierLimits(Tier.Free, PAID_LIMITS), FAIR_USE);
  assert.deepEqual(findTierLimits(Tier.Plus, {}), FAIR_USE);
  assert.deepEqual(findTierLimits(Tier.Pro, {}), FAIR_USE);
  assert.deepEqual(findTierLimits(Tier.Plus, PAID_LIMITS), PLUS);
  assert.deepEqual(findTierLimits(Tier.Pro, PAID_LIMITS), PRO);
});

test("a tier change needs a plain subscription id, a plain event id and a positive whole time", () => {
  assert.deepEqual(buildTierChange(SUB_A, Tier.Pro, "evt_01h", 5), { subscriptionId: SUB_A, tier: "pro", eventId: "evt_01h", changedAtMs: 5 });
  for (const [sub, id, at] of [[SUB_A, "", 5], [SUB_A, "evt 1", 5], [SUB_A, "e".repeat(129), 5], [SUB_A, "evt", 0], [SUB_A, "evt", 1.5], [SUB_A, "evt", Number.NaN],
    ["", "evt", 5], ["sub a", "evt", 5], ["s".repeat(129), "evt", 5]] as [string, string, number][]) {
    assert.equal(buildTierChange(sub, Tier.Pro, id, at), null, `${sub} ${id} ${at}`);
  }
});

test("the first change applies, the same event again is a duplicate, and an older one is stale", () => {
  const paid = change(Tier.Pro, "evt_b", 2_000);
  assert.deepEqual(decideSubscriptions(NO_SUBSCRIPTIONS, paid), { outcome: TierChangeOutcome.Applied, subscriptions: held([paid]) });
  assert.equal(decideTierChange(paid, paid), TierChangeOutcome.Duplicate);
  assert.equal(decideTierChange(paid, change(Tier.Free, "evt_a", 1_000)), TierChangeOutcome.Stale);
  assert.equal(decideTierChange(paid, change(Tier.Free, "evt_c", 3_000)), TierChangeOutcome.Applied);
});

test("two events at the same time end in the same tier whichever arrives first", () => {
  const first = change(Tier.Pro, "evt_a", 5_000);
  const second = change(Tier.Free, "evt_b", 5_000);
  assert.equal(decideTierChange(first, second), TierChangeOutcome.Applied);
  assert.equal(decideTierChange(second, first), TierChangeOutcome.Stale);
});

test("an account has the highest plan of any of its subscriptions", () => {
  assert.equal(toAccountTier(NO_SUBSCRIPTIONS), Tier.Free);
  assert.equal(toAccountTier(held([change(Tier.Free, "evt_1", 1)])), Tier.Free);
  assert.equal(toAccountTier(held([change(Tier.Free, "evt_1", 1), change(Tier.Plus, "evt_2", 2, SUB_B)])), Tier.Plus);
  assert.equal(toAccountTier(held([change(Tier.Pro, "evt_1", 1), change(Tier.Plus, "evt_2", 2, SUB_B)])), Tier.Pro);
  assert.equal(toAccountTier(held([change(Tier.Plus, "evt_1", 1), change(Tier.Pro, "evt_2", 2, SUB_B)])), Tier.Pro);
});

test("a subscription can move between plans, and the account follows its latest event", () => {
  const plus = change(Tier.Plus, "evt_1", 1_000);
  const pro = change(Tier.Pro, "evt_2", 2_000);
  const upgraded = decideSubscriptions(held([plus]), pro);
  assert.deepEqual(upgraded, { outcome: TierChangeOutcome.Applied, subscriptions: held([pro]) });
  const downgraded = decideSubscriptions(upgraded.subscriptions, change(Tier.Plus, "evt_3", 3_000));
  assert.equal(toAccountTier(downgraded.subscriptions), Tier.Plus);
});

test("when the row is full, a Plus subscription is dropped before a Pro one", () => {
  const pro = Array.from({ length: SUBSCRIPTIONS_MAX - 1 }, (_, n) => change(Tier.Pro, `evt_${n}`, 1_000 + n, `sub_${n}`));
  const plus = change(Tier.Plus, "evt_plus", 9_000, "sub_plus");
  const newest = change(Tier.Pro, "evt_new", 500, "sub_new");
  assert.deepEqual(decideSubscriptions(held([...pro, plus]), newest), { outcome: TierChangeOutcome.Applied, subscriptions: held([...pro, newest], 9_000) });
});

test("each subscription is ordered on its own, so one subscription's events never replace another's", () => {
  const paidA = change(Tier.Pro, "evt_2", 2_000);
  const canceledB = change(Tier.Free, "evt_3", 3_000, SUB_B);
  const afterB = decideSubscriptions(held([paidA]), canceledB);
  assert.deepEqual(afterB, { outcome: TierChangeOutcome.Applied, subscriptions: held([paidA, canceledB]) });
  assert.deepEqual(decideSubscriptions(afterB.subscriptions, change(Tier.Pro, "evt_1", 1_000, SUB_B)), { outcome: TierChangeOutcome.Stale, subscriptions: afterB.subscriptions });
  assert.deepEqual(decideSubscriptions(afterB.subscriptions, canceledB), { outcome: TierChangeOutcome.Duplicate, subscriptions: afterB.subscriptions });
  const canceledA = change(Tier.Free, "evt_4", 4_000);
  assert.deepEqual(decideSubscriptions(afterB.subscriptions, canceledA), { outcome: TierChangeOutcome.Applied, subscriptions: held([canceledA, canceledB]) });
});

test("the stored subscriptions stay bounded, dropping the oldest ended one first and a paid one never before an ended one", () => {
  const ended = Array.from({ length: SUBSCRIPTIONS_MAX }, (_, n) => change(Tier.Free, `evt_${n}`, 1_000 + n, `sub_${n}`));
  const paid = change(Tier.Pro, "evt_paid", 500, "sub_paid");
  assert.deepEqual(decideSubscriptions(held(ended), paid), { outcome: TierChangeOutcome.Applied, subscriptions: held([...ended.slice(1), paid], 1_000) });
  const allPaid = Array.from({ length: SUBSCRIPTIONS_MAX }, (_, n) => change(Tier.Pro, `evt_${n}`, 1_000 + n, `sub_${n}`));
  assert.deepEqual(decideSubscriptions(held(allPaid), change(Tier.Free, "evt_late", 9_000, "sub_late")), { outcome: TierChangeOutcome.Dropped, subscriptions: held(allPaid, 9_000) });
});

test("with five paid at once the oldest paid one is dropped, and it counts again from its next event", () => {
  const { owner } = buildOwner();
  for (let n = 1; n <= SUBSCRIPTIONS_MAX + 1; n++) assert.equal(owner.applyTierChange(change(Tier.Pro, `evt_${n}`, n * 1_000, `sub_${n}`)), TierChangeOutcome.Applied);
  assert.equal(owner.findTier(), Tier.Pro);
  for (let n = 2; n <= SUBSCRIPTIONS_MAX + 1; n++) owner.applyTierChange(change(Tier.Free, `evt_${n}_canceled`, 10_000 + n, `sub_${n}`));
  assert.equal(owner.findTier(), Tier.Free);
  assert.equal(owner.applyTierChange(change(Tier.Pro, "evt_1_renewed", 20_000, "sub_1")), TierChangeOutcome.Applied);
  assert.equal(owner.findTier(), Tier.Pro);
});

test("stored subscriptions are read back only when every entry and the dropped time are readable and no subscription repeats", () => {
  const entry = { subscriptionId: SUB_A, tier: "pro", eventId: "evt_1", changedAtMs: 7 };
  assert.deepEqual(parseStoredSubscriptions(undefined), { kind: "subscriptions", subscriptions: NO_SUBSCRIPTIONS });
  assert.deepEqual(parseStoredSubscriptions(held([entry] as TierChange[], 9)), { kind: "subscriptions", subscriptions: held([entry] as TierChange[], 9) });
  const tooMany = Array.from({ length: SUBSCRIPTIONS_MAX + 1 }, (_, n) => ({ ...entry, subscriptionId: `sub_${n}` }));
  for (const changes of [[{ ...entry, tier: "gold" }], [{ ...entry, subscriptionId: undefined }], [{ ...entry, changedAtMs: "7" }], [entry, { ...entry, eventId: "evt_2" }], tooMany, "paid", null]) {
    assert.deepEqual(parseStoredSubscriptions({ changes, droppedThroughMs: 0 }), { kind: "unreadable" }, JSON.stringify(changes));
  }
  for (const droppedThroughMs of [undefined, -1, 1.5, "9", Number.NaN, 2 ** 60]) {
    assert.deepEqual(parseStoredSubscriptions({ changes: [entry], droppedThroughMs }), { kind: "unreadable" }, String(droppedThroughMs));
  }
  for (const unreadable of [null, "paid", {}, [entry], { tier: "paid", eventId: "evt_1", changedAtMs: 7 }]) {
    assert.deepEqual(parseStoredSubscriptions(unreadable), { kind: "unreadable" }, JSON.stringify(unreadable));
  }
});

test("the owner object keeps, beside the usage counts, each subscription's tier, event id and time, and nothing else", () => {
  const { rows, owner } = buildOwner();
  assert.equal(owner.findTier(), Tier.Free);
  assert.equal(owner.applyTierChange(change(Tier.Pro, "evt_2", 2_000)), TierChangeOutcome.Applied);
  assert.deepEqual([...rows.rows], [["subscriptions", { changes: [{ subscriptionId: SUB_A, tier: "pro", eventId: "evt_2", changedAtMs: 2_000 }], droppedThroughMs: 0 }]]);
  assert.equal(owner.findTier(), Tier.Pro);
});

test("an unreadable stored row counts as free and is replaced by the next change", () => {
  const { owner } = buildOwner({ subscriptions: { changes: [{ tier: "gold" }], droppedThroughMs: 0 } });
  assert.equal(owner.findTier(), Tier.Free);
  assert.equal(owner.applyTierChange(change(Tier.Pro, "evt_1", 1)), TierChangeOutcome.Applied);
  assert.equal(owner.findTier(), Tier.Pro);
});

test("a late event for a subscription already dropped from the row is stale, and a subscription that begins later still applies", () => {
  const { owner } = buildOwner();
  for (let n = 1; n <= SUBSCRIPTIONS_MAX + 1; n++) {
    owner.applyTierChange(change(Tier.Pro, `evt_${n}_created`, n * 1_000, `sub_${n}`));
    owner.applyTierChange(change(Tier.Free, `evt_${n}_canceled`, n * 1_000 + 500, `sub_${n}`));
  }
  assert.equal(owner.applyTierChange(change(Tier.Pro, "evt_1_created", 1_000, "sub_1")), TierChangeOutcome.Stale);
  assert.equal(owner.findTier(), Tier.Free);
  assert.equal(owner.applyTierChange(change(Tier.Pro, "evt_6_created", 6_000, "sub_6")), TierChangeOutcome.Applied);
  assert.equal(owner.findTier(), Tier.Pro);
});

test("an ended subscription that arrives when four are paid is dropped at once and says so", () => {
  const { owner } = buildOwner();
  for (let n = 1; n <= SUBSCRIPTIONS_MAX; n++) owner.applyTierChange(change(Tier.Pro, `evt_${n}`, n * 1_000, `sub_${n}`));
  assert.equal(owner.applyTierChange(change(Tier.Free, "evt_late", 9_000, "sub_late")), TierChangeOutcome.Dropped);
  assert.equal(owner.applyTierChange(change(Tier.Pro, "evt_early", 8_000, "sub_late")), TierChangeOutcome.Stale);
  assert.equal(owner.findTier(), Tier.Pro);
});

test("two ended subscriptions with the same time drop the same one whichever arrived first", () => {
  const paid = Array.from({ length: SUBSCRIPTIONS_MAX - 1 }, (_, n) => change(Tier.Pro, `evt_p${n}`, 9_000 + n, `sub_p${n}`));
  const first = change(Tier.Free, "evt_a", 5_000, "sub_x");
  const second = change(Tier.Free, "evt_b", 5_000, "sub_y");
  for (const [earlier, later] of [[first, second], [second, first]]) {
    const { owner, rows } = buildOwner();
    for (const entry of [...paid, earlier, later]) owner.applyTierChange(entry);
    const kept = rows.rows.get("subscriptions").changes.map((entry: TierChange) => entry.subscriptionId).sort();
    assert.deepEqual(kept, ["sub_p0", "sub_p1", "sub_p2", "sub_y"], earlier.subscriptionId);
  }
});
