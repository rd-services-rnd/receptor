import { test } from "node:test";
import assert from "node:assert/strict";
import { signedIn } from "../support/set-world.ts";

test("the previous refresh replays its pair and an older refresh ends that sign-in alone", async () => {
  const { tokens: other, approveAll, exchange, send } = await signedIn();
  const current = await (await exchange(await approveAll())).json();
  const refresh = (token: string) => exchange("", { grant_type: "refresh_token", refresh_token: token });
  const ping = (token: string) => send("ping", {}, { Authorization: "Bearer " + token });
  const renewedOther = await refresh(other.refresh_token);
  assert.equal(renewedOther.status, 200);
  const wrongClient = { client_id: "wrong", grant_type: "refresh_token", refresh_token: current.refresh_token };
  assert.equal((await exchange("", wrongClient)).status, 400);
  const rotated = await refresh(current.refresh_token);
  assert.equal(rotated.status, 200);
  const next = await rotated.json();
  const retry = await refresh(current.refresh_token);
  assert.equal(retry.status, 200);
  const repeated = await retry.json();
  assert.equal(repeated.access_token, next.access_token);
  assert.equal(repeated.refresh_token, next.refresh_token);
  assert.equal((await exchange("", wrongClient)).status, 400);
  assert.equal((await ping(next.access_token)).status, 200);
  assert.equal((await refresh(next.refresh_token)).status, 200);
  assert.equal((await refresh(current.refresh_token)).status, 400);
  assert.deepEqual([
    (await ping(current.access_token)).status,
    (await ping(next.access_token)).status,
    (await refresh(next.refresh_token)).status,
  ], [401, 401, 400]);
  assert.equal((await ping((await renewedOther.json()).access_token)).status, 200);
});

for (const redeemed of [false, true]) {
  test(redeemed ? "using the replacement access ends refresh retries" : "late refresh reuse ends the whole session", async t => {
    const { tokens: pair, exchange, send } = await signedIn();
    const refresh = (refresh_token: string) => exchange("", { grant_type: "refresh_token", refresh_token });
    const ping = (token: string) => send("ping", {}, { Authorization: "Bearer " + token });
    const now = Date.now();
    let elapsed = 0;
    t.mock.method(Date, "now", () => now + elapsed);
    const next = await (await refresh(pair.refresh_token)).json();
    assert.equal((await ping(pair.access_token)).status, 200);
    elapsed = 12_000;
    const retry = await (await refresh(pair.refresh_token)).json();
    assert.equal(retry.access_token, next.access_token);
    if (redeemed) assert.equal((await ping(next.access_token)).status, 200);
    else elapsed = 60_000;
    assert.equal((await refresh(pair.refresh_token)).status, 400);
    assert.equal(retry.expires_in, 888);
    assert.equal((await ping(next.access_token)).status, 401);
    assert.equal((await refresh(next.refresh_token)).status, 400);
  });
}

test("a slower device set clock keeps a double refresh in the retry window", async t => {
  const { env, stores, exchange, tokens: pair } = await signedIn();
  const [id] = stores.keys();
  const set = env.AGENT_SET.get(env.AGENT_SET.idFromName(id));
  const rotate = set.rotate.bind(set);
  const now = Date.now();
  let inObject = false;
  t.mock.method(Date, "now", () => inObject ? now - 5000 : now);
  t.mock.method(set, "rotate", (...args: Parameters<typeof rotate>) => {
    inObject = true;
    try { return rotate(...args); } finally { inObject = false; }
  });
  const refresh = () => exchange("", { grant_type: "refresh_token", refresh_token: pair.refresh_token });
  const next = await refresh();
  const retry = await refresh();
  assert.equal(next.status, 200);
  assert.equal(retry.status, 200);
  assert.deepEqual(await retry.json(), await next.json());
});
