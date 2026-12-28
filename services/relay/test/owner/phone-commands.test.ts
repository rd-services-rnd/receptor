import { signedIn, ids } from "../support/set-world.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { buildNarrowStatement, NarrowKind } from "../../src/owner/narrow-command.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { ApiPath, PhoneResult } from "../../src/api/owner-api.ts";
import { PHONE_ANSWER_MAX_BYTES } from "../../src/gateway/phone-reply-text.ts";
import { toNarrowResult } from "../../src/owner/phone-narrowing.ts";
import { buildRetryReply, GATEWAY_TIMEOUT, WHY } from "../../src/gateway/retry-reply.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { buildWorld, linkOwnerPhone, ownerCookie, phoneId, worker } from "../support/gateway-world.ts";
import { isSignedBy, makeNarrowTestKeys } from "../support/narrow-keys.ts";

const keys = await makeNarrowTestKeys();
const APPLIED = '{"result":"applied"}';

interface SentFrame { method: string; path: string; headers: Record<string, string>; body: string }

const PAUSE = JSON.stringify({ phoneId, ref: null });
const REF = "abcd2345";
const pauseReply = (result: PhoneResult) => ({ phone: { phoneId, result } });

function postPause(env: Record<string, unknown>, body: string, cookie: string | null): Promise<Response> {
  return worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Pause, {
    method: "POST",
    headers: { Origin: GATEWAY_ORIGIN, "Content-Type": "application/json", ...(cookie ? { Cookie: cookie } : {}) },
    body,
  }), env as never);
}

async function buildSignedWorld(reply = APPLIED) {
  const world = await buildWorld(undefined, reply);
  world.env.RELAY_NARROW_KEY = keys.privateKeyText;
  await linkOwnerPhone(world.env);
  world.reached.length = 0;
  return world;
}

test("a pause reaches the owner's phone signed by the relay, and each command's number is above the last", async () => {
  const { env, phone, phoneRows, opened } = await buildSignedWorld();
  opened.length = 0;
  const res = await postPause(env, JSON.stringify({ phoneId, ref: REF }), await ownerCookie());
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("cache-control"), "no-store");
  assert.deepEqual(await res.json(), pauseReply(PhoneResult.Done));
  assert.deepEqual(opened.map((url) => [new URL(url).searchParams.get("account"), new URL(url).searchParams.get("purpose")]), [["user_owner1", "narrow"]]);
  const frame = phone.frames.at(-1) as unknown as SentFrame;
  assert.equal(frame.method, "POST");
  assert.equal(frame.path, "/narrow");
  assert.equal(frame.headers["content-type"], "application/json");
  const sent = JSON.parse(frame.body) as { seq: number; kind: string; ref: string; signature: string };
  assert.deepEqual(Object.keys(sent), ["seq", "kind", "ref", "signature"]);
  assert.equal(sent.kind, "pause_agent");
  assert.equal(sent.ref, REF);
  assert.equal(phoneRows.rows.get(StorageKey.NarrowSeq), sent.seq);
  const statement = buildNarrowStatement(phoneId, sent.seq, { kind: NarrowKind.PauseAgent, ref: REF });
  assert.equal(await isSignedBy(keys.publicKey, sent.signature, statement), true);
  const again = await postPause(env, PAUSE, await ownerCookie());
  assert.equal(again.status, 200);
  const next = JSON.parse((phone.frames.at(-1) as unknown as SentFrame).body) as { seq: number; kind: string; ref: string };
  assert.ok(next.seq > sent.seq);
  assert.deepEqual([next.kind, next.ref], ["pause", ""]);
});

test("a command that would widen, or that the relay can't read, reaches no phone", async () => {
  const { env, phone, reached } = await buildSignedWorld();
  const cookie = await ownerCookie();
  const unreadable = [{ phoneId }, { phoneId, ref: "ABCD" }, { phoneId, ref: "" }, { phoneId, ref: 5 }, { phoneId, ref: "a/b" }, { phoneId, ref: "a".repeat(33) }, { phoneId, ref: null, kind: "resume" }, { phoneId: "XYZ", ref: null }, { ref: null }, "pause", []];
  for (const body of [...unreadable.map((value) => JSON.stringify(value)), "", "x".repeat(10)]) {
    const res = await postPause(env, body, cookie);
    assert.equal(res.status, 400, body);
    assert.deepEqual(await res.json(), { error: "unreadable_request" }, body);
  }
  assert.deepEqual(phone.frames, []);
  assert.deepEqual(reached, []);
});

test("a command for another owner's phone reaches no phone", async () => {
  const { env, phone } = await buildSignedWorld();
  const other = await postPause(env, PAUSE, await ownerCookie("user_other"));
  assert.equal(other.status, 404);
  assert.deepEqual(await other.json(), { error: "unknown_phone" });
  assert.deepEqual(phone.frames, []);
});

test("with the signing secret unset or unreadable, a pause says so and reaches no phone", async () => {
  for (const secret of [undefined, "", "not-a-key"]) {
    const { env, phone, reached, phoneRows } = await buildWorld(undefined, APPLIED);
    await linkOwnerPhone(env);
    reached.length = 0;
    env.RELAY_NARROW_KEY = secret;
    const warn = console.warn;
    console.warn = () => {};
    try {
      for (const [cookie, status, reply] of [[await ownerCookie(), 200, pauseReply(PhoneResult.NotSetUp)], [null, 401, { error: "sign_in_required" }]] as const) {
        const res = await postPause(env, PAUSE, cookie);
        assert.equal(res.status, status, String(secret));
        assert.equal(res.headers.get("cache-control"), "no-store");
        assert.deepEqual(await res.json(), reply);
      }
    } finally { console.warn = warn; }
    assert.deepEqual(phone.frames, []);
    assert.deepEqual(reached, []);
    assert.equal(phoneRows.rows.has(StorageKey.NarrowSeq), false);
  }
});

test("when the phone's sequence can't grow any further, a pause is refused and nothing is stored or sent", async () => {
  const { env, phone, phoneRows } = await buildSignedWorld();
  phoneRows.rows.set(StorageKey.NarrowSeq, Number.MAX_SAFE_INTEGER);
  const warn = console.warn;
  const warnings: unknown[] = [];
  console.warn = (message: unknown) => { warnings.push(message); };
  try {
    const res = await postPause(env, PAUSE, await ownerCookie());
    assert.equal(res.status, 200);
    assert.equal(res.headers.get("cache-control"), "no-store");
    assert.deepEqual(await res.json(), pauseReply(PhoneResult.NotSetUp));
  } finally { console.warn = warn; }
  assert.deepEqual(warnings, ["Narrow sequence exhausted"]);
  assert.equal(phoneRows.rows.get(StorageKey.NarrowSeq), Number.MAX_SAFE_INTEGER);
  assert.deepEqual(phone.frames, []);
});

test("the dashboard is told whether the phone applied, refused, couldn't take the command, or wasn't reached", async () => {
  const warn = console.warn;
  console.warn = () => {};
  try {
    const cases: [Response, PhoneResult][] = [
      [new Response('{"result":"applied"}', { status: 200 }), PhoneResult.Done],
      [new Response('{"result":"refused"}', { status: 200 }), PhoneResult.Refused],
      [new Response("Not found", { status: 404 }), PhoneResult.NeedsUpdate],
      [new Response("This narrowing can't be read.", { status: 400 }), PhoneResult.NeedsUpdate],
      [new Response('{"result":"maybe"}', { status: 200 }), PhoneResult.NeedsUpdate],
      [new Response('{"result":"applied","extra":1}', { status: 200 }), PhoneResult.NeedsUpdate],
      [new Response("not json", { status: 200 }), PhoneResult.NeedsUpdate],
      [new Response('{"result":"applied"}' + " ".repeat(PHONE_ANSWER_MAX_BYTES), { status: 200 }), PhoneResult.NeedsUpdate],
      [buildRetryReply(...WHY.offline), PhoneResult.Offline],
      [buildRetryReply(...WHY.unknown), PhoneResult.Offline],
      [buildRetryReply(...GATEWAY_TIMEOUT), PhoneResult.NoAnswer],
    ];
    for (const [res, result] of cases) assert.equal(await toNarrowResult(res), result);
  } finally { console.warn = warn; }
});

test("an older phone that can't take commands is reported as needing an update, not as offline", async () => {
  const { env, phone } = await buildSignedWorld();
  const listeners = (phone as unknown as { listeners: { message?: ((event: { data: unknown }) => void)[] } }).listeners;
  phone.send = (text: string) => {
    const frame = JSON.parse(text) as { id: string };
    queueMicrotask(() => {
      for (const reply of [{ t: "head", id: frame.id, status: 404, headers: { "content-type": "text/plain" } }, { t: "chunk", id: frame.id, data: "Not found" }, { t: "end", id: frame.id }]) {
        for (const l of listeners.message ?? []) l({ data: JSON.stringify(reply) });
      }
    });
  };
  const warn = console.warn;
  console.warn = () => {};
  try {
    const res = await postPause(env, PAUSE, await ownerCookie());
    assert.deepEqual(await res.json(), pauseReply(PhoneResult.NeedsUpdate));
  } finally { console.warn = warn; }
});

test("a command over the size cap is refused as too large and reaches no phone", async () => {
  const { env, phone } = await buildSignedWorld();
  const res = await postPause(env, JSON.stringify({ phoneId, ref: "x".repeat(5 * 1024 * 1024) }), await ownerCookie());
  assert.equal(res.status, 413);
  assert.deepEqual(phone.frames, []);
});

test("disconnecting a connection from a phone's list also ends that agent's sign-in", async () => {
  const { env, get, send, exchange, tokens } = await signedIn(1, 900, [ids[0]]);
  env.RELAY_NARROW_KEY = keys.privateKeyText;
  const disconnect = (ref: string) => get(ApiPath.DisconnectConnection, JSON.stringify({ phoneId: ids[0], ref }));
  assert.equal((await disconnect("other")).status, 200);
  assert.equal((await send("ping")).status, 200);
  assert.deepEqual(await (await disconnect("agent" + ids[0])).json(), { isCutOff: true, phones: [{ phoneId: ids[0], result: PhoneResult.Done }] });
  assert.equal((await send("ping")).status, 401);
  assert.equal((await exchange("", { grant_type: "refresh_token", refresh_token: tokens.refresh_token })).status, 400);
});
