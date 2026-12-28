import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture, PhoneDO } from "../support/durable-objects.ts";

test("phone authentication accepts only a matching string hash and preserves read order", async () => {
  const hash = "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb";
  const authorization = `Bearer 0123456789ab.${"a".repeat(64)}`;
  const accepted = new Error("authenticated socket boundary");
  for (const secretHash of [hash, new String(hash), "wrong", 0, false, {}, [], null, undefined, Array(64).fill("x"), { length: 64 }]) {
    const f = fixture({ auth: secretHash === undefined ? {} : { secretHash } });
    f.ctx.getWebSockets = () => { throw accepted; };
    const phone = new PhoneDO(f.ctx, {});
    const req = new Request("https://example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } });
    if (secretHash === hash) {
      await assert.rejects(phone.fetch(req), (error) => error === accepted);
    } else {
      const response = await phone.fetch(req);
      assert.equal(response.status, 401);
      assert.equal(await response.text(), "Unknown phone");
    }
    assert.deepEqual(f.trace, [["kv.get", "retired"], ["kv.get", "auth"]]);
  }
  const f = fixture({ auth: { secretHash: null } });
  const phone = new PhoneDO(f.ctx, {});
  const response = await phone.fetch(new Request("https://example.test/v1/phone"));
  assert.equal(response.status, 426);
  assert.equal(await response.text(), "Expected a WebSocket");
  assert.deepEqual(f.trace, []);
  const missing = await phone.fetch(new Request("https://example.test/v1/phone", { headers: { Upgrade: "websocket" } }));
  assert.equal(missing.status, 401);
  assert.equal(await missing.text(), "Unknown phone");
  assert.deepEqual(f.trace, [["kv.get", "retired"]]);
});
