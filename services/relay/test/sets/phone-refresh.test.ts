import { RedirectingPhone } from "../support/gateway-world.ts";
import { PHONE_ANSWER_MAX_BYTES } from "../../src/gateway/phone-reply-text.ts";
import { PHONE_REFRESH_MS } from "../../src/sets/set-members.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { checkoutPhone } from "../support/agent-sign-in.ts";
import { ids, OWNER, signedIn } from "../support/set-world.ts";

async function session(count = 1) {
  const world = await signedIn(count, 10);
  const [id] = world.stores.keys();
  const set = world.env.AGENT_SET.get(world.env.AGENT_SET.idFromName(id));
  const renew = () => world.exchange("", { grant_type: "refresh_token", refresh_token: world.tokens.refresh_token });
  world.state.expires = 900;
  return { ...world, set, renew };
}

test("a stranded refresh on the only phone recovers without losing the connector", async () => {
  const { set, stores, exec, frames, renew } = await session();
  const previous = checkoutPhone(set, OWNER, ids[0]);
  const [db] = stores.values();
  const row = db.rows.get("set");
  row.members[0].access.deadlineMs = Date.now() - 1;
  db.rows.set("set", row);
  assert.equal(await (await exec("work-phone")).text(), "phone response");
  assert.deepEqual(frames.map(f => f.frame.path), ["/token", "/mcp"]);
  assert.equal(new URLSearchParams(frames[0].frame.body).get("refresh_token"), "refresh-" + ids[0]);
  assert.equal(await set.finishRefresh(ids[0], previous.lock, "signed_out"), "replaced");
  assert.equal(await (await exec("work-phone")).text(), "phone response");
  assert.equal((await renew()).status, 200);
});

test("a pending phone or another active phone permits renewal but a dead set cannot renew", async () => {
  for (const count of [2, 1]) {
    const { set, renew } = await session(count);
    const pending = checkoutPhone(set, OWNER, ids[0]);
    await set.finishRefresh(ids[0], pending.lock, "signed_out");
    const res = await renew();
    assert.equal(res.status, count === 1 ? 400 : 200);
    if (count === 1) assert.equal((await res.json()).error, "invalid_grant");
  }
  const { set, renew } = await session();
  assert.equal(checkoutPhone(set, OWNER, ids[0]).kind, "refresh");
  assert.equal((await renew()).status, 200);
});

function holdReply(env: Awaited<ReturnType<typeof session>>["env"]) {
  const phone = env.PHONE.get(env.PHONE.idFromName(ids[0]));
  const original = phone.fetch;
  const started = Promise.withResolvers<void>();
  const release = Promise.withResolvers<void>();
  phone.fetch = async (...args) => {
    started.resolve();
    await release.promise;
    return original(...args);
  };
  return { started, release };
}

test("a lost reply is retryable and two callers share one refresh attempt", async () => {
  const { exec, env, state, frames, set } = await session();
  const { started, release } = holdReply(env);
  state.tokenStatus = 504;
  const pending = exec("work-phone");
  await started.promise;
  assert.match(await (await exec("work-phone")).text(), /refreshing/);
  release.resolve();
  await pending;
  assert.equal(set.roster().members[0].signedOut, false);
  assert.deepEqual(frames.map(f => f.frame.path), ["/token"]);
  state.tokenStatus = 200;
  assert.equal(await (await exec("work-phone")).text(), "phone response");
  assert.deepEqual(frames.map(f => f.frame.path), ["/token", "/token", "/mcp"]);
  assert.equal(frames[0].frame.body, frames[1].frame.body);
});

test("a disconnect between a lost reply and retry cannot be reversed", async () => {
  const { exec, state, renew, frames, set } = await session();
  state.tokenStatus = 504;
  await exec("work-phone");
  state.tokenStatus = 400;
  assert.equal((await exec("work-phone")).status, 401);
  assert.equal(checkoutPhone(set, OWNER, ids[0]).kind, "signed_out");
  state.tokenStatus = 200;
  assert.equal((await renew()).status, 400);
  assert.equal((await exec("work-phone")).status, 401);
  assert.equal(frames.filter(f => f.frame.path === "/token").length, 2);
});

test("a socket failure releases the lock and a replay with expired access keeps the next refresh", async () => {
  const { exec, state, frames, env, set } = await session();
  const phone = env.PHONE.get(env.PHONE.idFromName(ids[0]));
  const original = phone.fetch;
  phone.fetch = async () => { throw new Error("socket closed"); };
  await exec("work-phone");
  phone.fetch = original;
  assert.equal(set.roster().members[0].signedOut, false);
  state.expires = 0;
  state.successor = "next";
  await exec("work-phone");
  assert.deepEqual(frames.map(f => f.frame.path), ["/token"]);
  state.expires = 900;
  assert.equal(await (await exec("work-phone")).text(), "phone response");
  assert.equal(new URLSearchParams(frames[1].frame.body).get("refresh_token"), "next");
});

test("a caller that leaves while the phone rotates does not strand its lock", async () => {
  const { env, mcp, frames, exec } = await session();
  const { started, release } = holdReply(env);
  const abort = new AbortController();
  const tasks: Promise<unknown>[] = [];
  const body = JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "exec", arguments: { device: "work-phone", cmd: "pwd" } } });
  const request = mcp(body, {}, abort.signal, { waitUntil: task => tasks.push(task) });
  await started.promise;
  abort.abort();
  assert.equal(tasks.length, 1);
  release.resolve();
  await Promise.all(tasks);
  assert.equal((await request).status, 204);
  assert.deepEqual(frames.map(f => f.frame.path), ["/token"]);
  assert.equal(await (await exec("work-phone")).text(), "phone response");
  assert.equal(frames.filter(f => f.frame.path === "/token").length, 1);
});

for (const drop of [false, true]) {
  test(drop ? "a socket lost during a token body permits retry" : "a silent phone releases its refresh at the short deadline", async t => {
    const { env, exec, set } = await session();
    const phone = env.PHONE.get(env.PHONE.idFromName(ids[0]));
    const original = phone.fetch;
    const sent = Promise.withResolvers<void>();
    t.mock.timers.enable({ apis: ["Date", "setTimeout"], now: Date.now() });
    phone.fetch = async () => ({ status: 101, webSocket: new class extends RedirectingPhone {
      send(data: string) {
        sent.resolve();
        if (!drop) return;
        const head = { t: "head", id: JSON.parse(data).id, status: 200, headers: {} };
        for (const listener of this.listeners.message) listener({ data: JSON.stringify(head) });
        for (const listener of this.listeners.close) listener({ data: "" });
      }
    }("") });
    const pending = exec("work-phone");
    await sent.promise;
    if (!drop) {
      t.mock.timers.tick(PHONE_REFRESH_MS - 1);
      assert.equal(checkoutPhone(set, OWNER, ids[0]).kind, "busy");
      t.mock.timers.tick(1);
    }
    await pending;
    phone.fetch = original;
    assert.equal(await (await exec("work-phone")).text(), "phone response");
  });
}

test("an oversized token reply is dropped, whatever it says, and the phone can refresh once it answers properly", async () => {
  const { exec, state, set, frames } = await session();
  state.padding = " ".repeat(PHONE_ANSWER_MAX_BYTES);
  for (const status of [200, 400]) {
    state.tokenStatus = status;
    await (await exec("work-phone")).text();
    assert.equal(set.roster().members[0].signedOut, false);
  }
  assert.deepEqual(frames.map(f => f.frame.path), ["/token", "/token"]);
  Object.assign(state, { padding: "", tokenStatus: 200 });
  assert.equal(await (await exec("work-phone")).text(), "phone response");
});
