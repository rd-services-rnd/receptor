import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { listRelaySources } from "../support/relay-sources.ts";

const sources = listRelaySources().filter(([name]) => name.endsWith(".ts")).map(([name, text]) => ({ name, text }));
const durableObjects = sources.filter((s) => /extends (DurableObject|StoredSet|SetLifecycle|SetJoins|SetAdditions)\b/.test(s.text));

test("the relay has Durable Objects to check", () => {
  assert.deepEqual(durableObjects.map((s) => s.name).sort(), ["owner/link-codes.ts", "owner/owner.ts", "phone/phone.ts", "phone/shared-apns-token.ts", "sets/agent-set.ts", "sets/set-additions.ts", "sets/set-joins.ts", "sets/set-lifecycle.ts", "sets/stored-set.ts"]);
});

test("no source keeps an object awake with a repeating timer", () => {
  for (const { name, text } of sources) assert.doesNotMatch(text, /\bsetInterval\s*\(/, name);
});

test("every object that takes a WebSocket accepts it through the hibernation API and answers pings without waking", () => {
  for (const { name, text } of durableObjects) {
    if (!/\bWebSocketPair\b/.test(text)) continue;
    assert.match(text, /this\.ctx\.acceptWebSocket\(/, name);
    assert.match(text, /setWebSocketAutoResponse\(/, name);
    assert.doesNotMatch(text, /\.accept\(\s*\)/, name);
    assert.doesNotMatch(text, /addEventListener\(\s*["'](message|close|error)["']/, name);
  }
});

test("a phone no account owns arms no alarm when its socket closes", async () => {
  const f = fixture({ id: "0123456789ab" }, [{ send: () => {}, close: () => {} }]);
  const phone = new PhoneDO(f.ctx, {});
  await phone.webSocketClose(f.ctx.getWebSockets()[0] as WebSocket);
  assert.deepEqual(f.alarms, []);
});
