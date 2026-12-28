import { test } from "node:test";
import assert from "node:assert/strict";
import { GatewayPurpose } from "../../src/gateway/gateway-frame.ts";
import { decideRequestAdmission } from "../../src/phone/request-admission.ts";
import { addToMinute, type MinuteCount, UNCOUNTED_PER_MINUTE, UncountedRequest } from "../../src/usage/uncounted-requests.ts";
import { fixture, OwnerDO } from "../support/durable-objects.ts";

const NOW_MS = Date.UTC(2026, 11, 22, 14);

function buildOwner({ isAdmitted = true, isBlocked = false } = {}) {
  const asked: string[] = [];
  const record = (name: string, value: unknown) => () => { asked.push(name); return Promise.resolve(value); };
  const owner = {
    isBlocked: record("isBlocked", isBlocked), admitUncounted: record("admitUncounted", isAdmitted),
    decideDataLimit: record("decideDataLimit", { state: { kind: "within" } }), decideFileLinkAdmission: record("decideFileLinkAdmission", { kind: "admitted" }),
  };
  return { owner: owner as never, asked };
}

test("uncounted requests are added up a minute at a time", () => {
  let minute: MinuteCount | undefined;
  for (let i = 0; i < 5; i++) minute = addToMinute(minute, NOW_MS + i);
  assert.equal(minute!.count, 5);
  assert.equal(addToMinute(minute, NOW_MS + 59_000).count, 6);
  assert.equal(addToMinute(minute, NOW_MS + 60_000).count, 1);
});

test("each kind of uncounted request has its own allowance, stores nothing and leaves the day's calls alone", () => {
  const { ctx, rows } = fixture({});
  const owner = new OwnerDO(ctx, {} as never);
  for (const kind of Object.values(UncountedRequest)) {
    for (let i = 0; i < UNCOUNTED_PER_MINUTE[kind]; i++) assert.equal(owner.admitUncounted(kind, NOW_MS), true, kind);
    assert.equal(owner.admitUncounted(kind, NOW_MS), false, kind);
  }
  assert.equal(owner.admitUncounted(UncountedRequest.Handshake, NOW_MS + 60_000), true);
  assert.equal(owner.admitToolCall(NOW_MS).state.kind, "within");
  assert.equal(owner.listUsage(NOW_MS).day.requests, 1);
  assert.deepEqual([...rows.keys()].filter((key) => !key.startsWith("usage-")), []);
});

test("an owner read is admitted without touching the agent call count", async () => {
  const { owner, asked } = buildOwner();
  assert.deepEqual(await decideRequestAdmission(owner, GatewayPurpose.OwnerRead, NOW_MS), { kind: "admitted", purpose: GatewayPurpose.OwnerRead });
  assert.deepEqual(asked, ["isBlocked", "admitUncounted"]);
});

test("too many owner reads are refused without telling the phone about a limit", async () => {
  const admission = await decideRequestAdmission(buildOwner({ isAdmitted: false }).owner, GatewayPurpose.OwnerRead, NOW_MS);
  assert.equal(admission.kind, "refused");
  assert.equal(admission.reply.status, 429);
});

test("a blocked account's reads are refused", async () => {
  const { owner, asked } = buildOwner({ isBlocked: true });
  assert.equal((await decideRequestAdmission(owner, GatewayPurpose.OwnerRead, NOW_MS)).kind, "refused");
  assert.deepEqual(asked, ["isBlocked"]);
});

test("what an agent sends a phone is held to the month's data and not counted again", async () => {
  const { owner, asked } = buildOwner();
  await decideRequestAdmission(owner, GatewayPurpose.DeviceSet, NOW_MS);
  assert.deepEqual(asked, ["isBlocked", "decideDataLimit"]);
});

test("a dashboard command is admitted without asking the account anything", async () => {
  const { owner, asked } = buildOwner({ isAdmitted: false, isBlocked: true });
  assert.deepEqual(await decideRequestAdmission(owner, GatewayPurpose.Narrow, NOW_MS), { kind: "admitted", purpose: GatewayPurpose.Narrow });
  assert.deepEqual(asked, []);
});
