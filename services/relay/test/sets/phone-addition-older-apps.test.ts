import assert from "node:assert/strict";
import { test } from "node:test";
import { isJsonObject } from "../../src/shared/logic.ts";
import { namespace } from "../support/gateway-world.ts";
import { OLDER_ANDROIDS, OLDER_IPHONES } from "../support/older-apps.ts";
import { additionWorld, OTHER } from "../support/phone-addition-world.ts";
import { makeNarrowTestKeys } from "../support/narrow-keys.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

for (const { name, headers, hasPushToken } of [...OLDER_IPHONES, ...OLDER_ANDROIDS]) {
  for (const isReplaced of [true, false]) {
    test("a new phone " + (isReplaced ? "replaces" : "joins") + " a phone on " + name + ", which hears only what it already understands", async (t) => {
      const world = await additionWorld();
      const { PHONE } = world.env;
      const wake = await setupWakeWorld({ phoneId: OTHER, sets: { ...world.env, RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText }, hasIosToken: hasPushToken });
      t.after(wake.restore);
      world.env.PHONE = namespace((id) => id === OTHER ? wake.phoneObj : PHONE.get(id)) as typeof PHONE;
      const { received } = await wake.connectPhone({ ok: true }, headers);
      await wake.clock.settle();
      received.length = 0;
      assert.deepEqual(await world.finish(await world.start(isReplaced ? "tablet" : undefined)), { device: "old" });
      await wake.clock.settle();
      const told = received.map((frame) => {
        assert.ok(isJsonObject(frame) && typeof frame.body === "string");
        const { kind, ref } = JSON.parse(frame.body);
        return { path: frame.path, kind, ref };
      });
      assert.deepEqual(told, isReplaced ? [{ path: "/narrow", kind: "revoke", ref: "agent" + OTHER }] : []);
      assert.deepEqual(await world.listPhones(), isReplaced ? ["work-phone", "old"] : ["work-phone", "tablet", "old"]);
      assert.deepEqual(wake.pushes, []);
    });
  }
}
