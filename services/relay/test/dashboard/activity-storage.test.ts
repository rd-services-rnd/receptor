import { test } from "node:test";
import { enablePhoneUpgrades, PhoneSocket } from "../support/phone-upgrades.ts";
import assert from "node:assert/strict";
import { fixture, OwnerDO, PhoneDO } from "../support/durable-objects.ts";
import { GATEWAY_REQUEST_TAG } from "../../src/gateway/gateway-frame.ts";
import { UsageKey } from "../../src/usage/meter.ts";

const id = "0123456789abcdef0123456789abcdef";
const marker = "activity-detail-that-must-never-be-stored";

enablePhoneUpgrades();

function isWrite(call: unknown): call is [string, ...unknown[]] {
  return Array.isArray(call) && ["put", "kv.put", "delete", "kv.delete"].includes(call[0] as string);
}

test("an Activity read passes through the phone's object and nothing of it is written to storage", async () => {
  const owner = fixture({});
  const ownerObject = new OwnerDO(owner.ctx as never, {} as never);
  const phoneSocket = new PhoneSocket<string>();
  const phone = fixture({ id: "0123456789ab", owner: "user_owner1", auth: { secretHash: "x", host: "0123456789ab.example.test", created: 1 } }, [phoneSocket]);
  const object = new PhoneDO(phone.ctx as never, { OWNER: { idFromName: (name: string) => name, get: () => ownerObject } } as never);

  const opened = await object.fetch(new Request(`https://phone/gateway?id=${id}&account=user_owner1`, { headers: { Upgrade: "websocket" } }));
  assert.equal(opened.status, 101);
  const [request] = phone.ctx.getWebSockets(GATEWAY_REQUEST_TAG) as PhoneSocket<string>[];
  await object.webSocketMessage(request as never, JSON.stringify({ t: "req", id, method: "GET", path: "/activity?limit=50", headers: {}, body: "" }));
  const page = JSON.stringify({ entries: [{ type: "detail", seq: 3, ts: 3000, action: "revoke", connection: "owner", detail: marker, outcome: "ok" }], more: false });
  for (const frame of [
    { t: "head", id, status: 200, headers: { "content-type": "application/json" } },
    { t: "chunk", id, data: page },
    { t: "end", id },
  ]) await object.webSocketMessage(phoneSocket as never, JSON.stringify(frame));

  assert.ok(request.sent.some((text) => text.includes(marker)));
  assert.deepEqual(phone.trace.filter(isWrite), []);
  const ownerWrites = owner.trace.filter(isWrite);
  assert.ok(ownerWrites.length > 0);
  for (const [kind, key, value] of ownerWrites) {
    assert.equal(kind, "kv.put");
    assert.ok(String(key).startsWith(UsageKey.Prefix), String(key));
    assert.deepEqual(Object.keys(value as object).sort(), ["bytes", "durationMs", "requests"]);
  }
  const everything = JSON.stringify([phone.trace, owner.trace, [...phone.rows], [...owner.rows], request.attachment]);
  assert.equal(everything.includes(marker), false);
  assert.equal(everything.includes("revoke"), false);
});
