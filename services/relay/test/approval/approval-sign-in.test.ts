import { createHash } from "node:crypto";
import { test } from "node:test";
import assert from "node:assert/strict";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { PHONE_ANSWER_MAX_BYTES } from "../../src/gateway/phone-reply-text.ts";
import { ids, setWorld } from "../support/set-world.ts";
import { readSetAccess } from "../../src/sets/set-oauth.ts";

const STUDIO = "000000000004";
const phoneFields = (phones: string[]) => new URLSearchParams(phones.map((id) => ["phone", id]));

for (const isJson of [false, true]) {
  const phones = isJson ? "phones that answer in JSON" : "phones that answer with a page";

  test(`every chosen phone sees its own PKCE pair, with ${phones}`, async () => {
    const { state, env, frames, stores, secret, approveAll, exchange } = await setWorld();
    state.isJson = isJson;
    const code = await approveAll();
    assert.deepEqual(frames.map(({ id }) => id), [ids[0], ids[0], ids[0], ids[1], ids[1], ids[1]]);
    for (const offset of [0, 3]) {
      const query = new URL(frames[offset].frame.path, GATEWAY_ORIGIN).searchParams;
      const form = new URLSearchParams(frames[offset + 2].frame.body);
      assert.equal(createHash("sha256").update(form.get("code_verifier")!).digest("base64url"), query.get("code_challenge"));
      assert.equal(form.get("code"), "private-" + frames[offset].id);
      assert.notEqual(query.get("state"), "outer");
    }
    for (const bad of [{ code_verifier: "x".repeat(64) }, { redirect_uri: "https://other.test/" }, { client_id: "wrong" }, { resource: "https://other.test/mcp" }]) {
      assert.equal((await exchange(code, bad)).status, 400);
    }
    const tokens = await (await exchange(code)).json();
    assert.equal((await exchange(code)).status, 400);
    const grant = await readSetAccess(secret, GATEWAY_ORIGIN, tokens.access_token);
    assert.ok(grant);
    const stored = JSON.stringify([...stores.get(grant.id)!.rows]);
    for (const value of [grant.key, tokens.refresh_token, "access-" + ids[0], "refresh-" + ids[1]]) assert.ok(!stored.includes(value));
    const refresh = { grant_type: "refresh_token", refresh_token: tokens.refresh_token };
    delete env.DEVICE_SET_KEY;
    assert.equal((await exchange("", refresh)).status, 400);
    env.DEVICE_SET_KEY = secret;
    const rotated = await (await exchange("", refresh)).json();
    const repeated = await (await exchange("", refresh)).json();
    assert.deepEqual(repeated, { ...rotated, expires_in: repeated.expires_in });
  });

  test(`the relay draws the waiting page with the app, the phone and the number, with ${phones}`, async () => {
    const { state, get, begin, check } = await setWorld();
    state.isJson = isJson;
    state.isWaiting = true;
    const step = await begin();
    const page = await (await get(step)).text();
    assert.match(page, /<h1>Approve on Work phone<\/h1>/);
    assert.match(page, /<b><bdi>client\.example<\/bdi><\/b> wants to connect/);
    assert.match(page, /<p class="match">42<\/p>/);
    assert.doesNotMatch(page, /http-equiv/);
    const reply = await check(step);
    assert.equal(reply.kind, "waiting");
    assert.deepEqual({ ...reply, secondsLeft: 0 }, { kind: "waiting", matchNumber: "42", notice: null, secondsLeft: 0 });
  });
}

test("opening or reloading any approval page asks no phone and saves nothing", async () => {
  const { state, start, get, begin, frames, stores } = await setWorld();
  state.isWaiting = true;
  for (let visit = 0; visit < 3; visit++) assert.equal((await get(start)).status, 200);
  assert.equal(frames.length, 0);
  assert.equal(stores.size, 0);
  const step = await begin();
  const saved = JSON.stringify([...stores.values()].map(({ rows }) => [...rows]));
  for (let visit = 0; visit < 3; visit++) assert.equal((await get(step)).status, 200);
  assert.equal(frames.length, 1);
  assert.equal(JSON.stringify([...stores.values()].map(({ rows }) => [...rows])), saved);
});

test("the page to choose phones needs the relay's key", async () => {
  const { env, get, start } = await setWorld();
  delete env.DEVICE_SET_KEY;
  assert.equal((await get(start)).status, 503);
});

test("finishing after one approval gives one grant and leaves the other phone out", async () => {
  const { begin, moveOn, finish, frames, exchange } = await setWorld();
  const second = await moveOn(await begin([ids[1], ids[0]]));
  assert.equal((await exchange(await finish(second))).status, 200);
  assert.deepEqual(frames.map(({ id }) => id), [ids[1], ids[1], ids[1], ids[0]]);
});

test("a forged callback from the second phone adds nothing and the first phone can still finish", async () => {
  const { get, begin, moveOn, finish, frames, locations, exchange } = await setWorld();
  const second = await moveOn(await begin());
  locations.set(ids[1], "https://client.example/callback?code=wrong&state=wrong");
  const failed = await moveOn(second);
  assert.match(await (await get(failed)).text(), /Couldn't confirm approval on Tablet/);
  assert.equal((await exchange(await finish(failed))).status, 200);
  assert.equal(frames.filter(({ frame }) => frame.path === "/token").length, 1);
});

test("a phone that refuses can be asked again without losing the first approval", async () => {
  const { state, get, begin, check, press, moveOn, readCode, exchange } = await setWorld();
  const first = await begin();
  state.pairingClosed = true;
  const refused = await moveOn(first);
  const page = await (await get(refused)).text();
  assert.match(page, /Couldn't connect Tablet/);
  assert.match(page, /Work phone<\/span><span class="choice-sub">Approved/);
  assert.match(page, /Finish with 1 phone/);
  assert.doesNotMatch(page, /Connect an agent/);
  state.pairingClosed = false;
  const again = (await press(refused, "ask")).headers.get("location")!;
  assert.equal((await exchange(readCode(await moveOn(again)))).status, 200);
});

test("a phone the relay can't use is shown but can't be chosen", async () => {
  const { start, get, frames, stores } = await setWorld();
  const page = await (await get(start)).text();
  assert.match(page, new RegExp(`value="${ids[2]}" disabled`));
  assert.match(page, /Update needed/);
  for (const chosen of [[], [ids[2]], [ids[0], ids[0]], [ids[0], ids[2]], [ids[0], "ffffffffffff"]]) {
    const refused = await get(start, phoneFields(chosen));
    assert.equal(refused.status, 400);
    assert.match(await refused.text(), chosen.length === 0 ? /Choose at least one phone/ : /Choose again/);
  }
  assert.equal(frames.length, 0);
  assert.equal(stores.size, 0);
});

test("a phone without named approvals needs an update", async () => {
  const { start, get, state, frames } = await setWorld([ids[0]]);
  state.named = false;
  assert.match(await (await get(start)).text(), /Update needed/);
  assert.equal((await get(start, phoneFields([ids[0]]))).status, 400);
  assert.equal(frames.length, 0);
});

test("a phone that stops being usable after it was chosen starts no sign-in", async () => {
  const { start, get, state, frames, stores } = await setWorld([ids[0]]);
  let checks = 0;
  Object.defineProperty(state, "named", { get: () => ++checks === 1 });
  const response = await get(start, phoneFields([ids[0]]));
  assert.equal(checks, 2);
  assert.equal(response.headers.get("location"), null);
  assert.equal(frames.length, 0);
  assert.equal(stores.size, 0);
});

test("an offline phone shows when it was last seen", async () => {
  const { state, get, start } = await setWorld();
  state.offline.add(ids[1]);
  state.lastSeenMs = Date.now() - 86_400_000;
  const page = await (await get(start)).text();
  assert.match(page, /Last seen yesterday/);
  assert.match(page, new RegExp(`value="${ids[0]}" checked`));
});

test("a request that starts from another site asks no phone", async () => {
  const { start, get, frames } = await setWorld();
  assert.equal((await get(start, phoneFields([ids[0]]), "https://elsewhere.test")).status, 403);
  assert.equal(frames.length, 0);
});

test("a redirect that would run script is refused", async () => {
  const { start, get } = await setWorld();
  for (const redirect of ["javascript:alert(1)", "data:text/html,x", "vbscript:x"]) {
    const path = start.replace(encodeURIComponent("https://client.example/callback"), encodeURIComponent(redirect));
    assert.notEqual(path, start);
    assert.equal((await get(path)).status, 400);
  }
});

test("three phones approve in the order they were chosen", async () => {
  const { approveAll, frames } = await setWorld([...ids, STUDIO]);
  await approveAll([ids[0], ids[1], STUDIO]);
  assert.deepEqual(frames.filter(({ frame }) => frame.path === "/token").map(({ id }) => id), [ids[0], ids[1], STUDIO]);
});

test("each phone gets one named, timed request for its own approval", async () => {
  const { begin, frames } = await setWorld();
  await begin();
  const { path, headers } = frames[0].frame;
  const request = JSON.parse(headers["x-receptor-approval"]);
  assert.equal(request.name, "Work phone");
  assert.equal(request.id, new URL(path, GATEWAY_ORIGIN).searchParams.get("state"));
  assert.ok(request.ttlMs > 0 && request.ttlMs <= 180_000);
  assert.equal(frames.length, 1);
});

test("an earlier step leads to the current one, and a step from another sign-in has ended", async () => {
  const { get, begin, moveOn, press, frames } = await setWorld();
  const first = await begin();
  const second = await moveOn(first);
  const reopened = await get(first);
  assert.deepEqual([reopened.status, reopened.headers.get("location")], [303, second]);
  const asked = frames.length;
  assert.equal((await press(first, "ask")).headers.get("location"), first);
  assert.equal(await moveOn(first), first);
  assert.equal(frames.length, asked);
  const other = await get("/authorize/wait?device_set=" + "0".repeat(32));
  assert.equal(other.status, 400);
  assert.match(await other.text(), /This sign-in has ended/);
});

test("the page names every known refusal and hides an unknown one", async () => {
  for (const reason of ["approval_expired", "paused", "client_unreadable", "invalid_reply", "over_limit", "unknown"]) {
    const { get, begin, state } = await setWorld();
    state.refusal = reason;
    const page = await (await get(await begin())).text();
    assert.ok(page.includes(`data-reason="${reason === "unknown" ? "no_receipt" : reason}"`), reason);
  }
});

test("a phone joining an app that another phone already uses is asked once the app has collected its sign-in", async () => {
  const { approveAll, exchange, asked } = await setWorld();
  assert.equal((await exchange(await approveAll([ids[0]]))).status, 200);
  assert.deepEqual(asked.splice(0), [ids[0]]);
  assert.equal((await exchange(await approveAll([ids[1]]))).status, 200);
  assert.ok(asked.includes(ids[1]));
});

test("a phone that drops offline while the owner answers keeps its request", async () => {
  const { state, begin, check, moveOn, frames } = await setWorld([ids[0]]);
  state.isWaiting = true;
  const step = await begin([ids[0]]);
  state.offline.add(ids[0]);
  const reply = await check(step);
  assert.deepEqual([reply.kind, reply.kind === "waiting" && reply.notice], ["waiting", "Open Receptor on Work phone."]);
  assert.equal(frames.length, 1);
  state.offline.clear();
  state.isWaiting = false;
  assert.match(await moveOn(step), /^https:\/\/client\.example\/callback\?/);
});

test("an oversized approval answer from a phone doesn't approve it, and its code is never redeemed", async () => {
  const { state, frames, begin, get, moveOn } = await setWorld();
  state.isJson = true;
  const step = await begin(ids.slice(0, 1));
  state.padding = " ".repeat(PHONE_ANSWER_MAX_BYTES);
  assert.match(await (await get(await moveOn(step))).text(), /Couldn't connect/);
  assert.ok(frames.every(({ frame }) => frame.path !== "/token"));
});
