import { test } from "node:test";
import assert from "node:assert/strict";
import { type ControlRoute, parseControlRoute } from "../../src/control/control-input.ts";
import { MAX_BODY } from "../../src/gateway/forward-input.ts";
import { buildUploadLimitText, BYTES_PER_MB, UPLOAD_LIMIT_TEMPLATE } from "../../src/gateway/gateway-files.ts";
import { buildForwardedHeaders } from "../../src/gateway/gateway-forward.ts";
import { BINARY_HEADER_BYTES, BinaryKind } from "../../src/gateway/gateway-binary.ts";
import { BODY_BYTES_FIELD, buildCancelFrame, buildConnectionReadyFrame, buildCreditFrame, buildOwnerFrame, buildRequestFrames, buildRouteFrame, ROUTE_READY_FIELD, END_FAILED_FIELD, FORWARDED_REQUEST_HEADERS, OWNER_ACCOUNT_FIELD, parseGatewayReply, parseRequestFrameFor, type PhoneOwner, REPLY_WINDOW_BYTES, REQUEST_LENGTH_HEADER } from "../../src/gateway/gateway-frame.ts";
import { ApiPath } from "../../src/api/owner-api.ts";
import { MCP_PATH } from "../../src/gateway/gateway-path.ts";
import { buildRouteTag } from "../../src/gateway/gateway-route.ts";
import { buildLimitLine, FairUseLimit } from "../../src/usage/limits.ts";
import { NarrowKind, parseNarrowResult, parseNarrowSigningKey, signNarrowCommand } from "../../src/owner/narrow-command.ts";
import { sha256Hex } from "../../src/shared/logic.ts";
import { PLATFORM_HEADER, PLATFORMS, PhoneSocketHeader } from "../../src/phone/phone-status.ts";
import { ACTIVITY_GRACE_MS, ACTIVITY_TOKEN_FIELDS, ACTIVITY_TOKEN_PATH, APNS_PAYLOAD_FIELDS, ApnsEnvironment, PUSH_TOKEN_FIELDS, PUSH_TOKEN_PATH, SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { WAKE_DEBOUNCE_MS } from "../../src/phone/wake-limit.ts";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { buildWorld, linkOwnerPhone, ownerCookie, phoneId, routeKey, worker } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { makeNarrowTestKeys } from "../support/narrow-keys.ts";
import { readProtocolRelay } from "../support/protocol-relay-file.ts";
import { buildApkObjectName, buildRuntimeApkObjectName, buildSandboxApkObjectName, MAX_APK_BYTES, MAX_BUILD, MAX_NOTE_CHARS, MAX_NOTES, NO_FEED_ERROR, parseUpdateBuild, SANDBOX_APK_FIELDS, UPDATE_APK_PATH_PREFIX, UPDATE_FEED_FIELDS, UPDATE_FEED_OBJECT, UPDATE_FEED_PATH, UPDATE_RUNTIME_PATH_PREFIX, UPDATE_SANDBOX_PATH_PREFIX } from "../../src/control/update-feed.ts";

const { gateway, control, updates, narrowing, pushWake } = readProtocolRelay();
const REQUEST_ID = "0123456789abcdef0123456789abcdef";
const PHONE_FRAME_SAMPLES: Record<string, unknown> = { id: REQUEST_ID, status: 200, headers: {}, data: "x", ref: "agent", name: "Claude", needsCard: false };

function toSorted(values: Iterable<string>): string[] {
  return [...values].sort();
}

function toCallNames(calls: { method: string; path: string }[]): string[] {
  return toSorted(calls.map((call) => `${call.method} ${call.path}`));
}

function buildPhoneFrameWithout(type: string, missing: string | null): string {
  const fields = gateway.frames[type].fields.filter((name) => name !== missing).map((name) => {
    assert.ok(name in PHONE_FRAME_SAMPLES, `No sample value for the field ${name} of the ${type} frame`);
    return [name, PHONE_FRAME_SAMPLES[name]];
  });
  return JSON.stringify({ [gateway.frameField]: type, ...Object.fromEntries(fields) });
}

function listFrameTypesFrom(sender: string): string[] {
  return Object.entries(gateway.frames).filter(([, frame]) => frame.from === sender).map(([type]) => type);
}

test("the frames the relay sends carry exactly the type field and the fields in the protocol file", () => {
  const sent = [
    buildRequestFrames(REQUEST_ID, "POST", MCP_PATH, {}, "")[0] as string,
    buildCancelFrame(REQUEST_ID),
    buildCreditFrame(REQUEST_ID, 1),
    buildRouteFrame(`${phoneId}.${"c".repeat(32)}.`),
    buildOwnerFrame({ isLinked: false }),
    buildConnectionReadyFrame("agent"),
    buildLimitLine({ kind: "over", limit: FairUseLimit.RequestsPerDay, used: 1, allowed: 2, retryAfterSeconds: 3, period: "2026-11-17" }),
  ].map((text) => JSON.parse(text) as Record<string, unknown>);
  const fieldsByType = Object.fromEntries(sent.map((frame) => [frame[gateway.frameField], toSorted(Object.keys(frame).filter((name) => name !== gateway.frameField))]));
  const pinned = Object.fromEntries(listFrameTypesFrom("relay").map((type) => [type, toSorted([...gateway.frames[type].fields, ...(type === "route" ? [ROUTE_READY_FIELD] : [])])]));
  assert.deepEqual(fieldsByType, pinned);
});

test("the owner frame carries its one field in the protocol file as a JSON boolean, and the account only when it is known", () => {
  const [field] = gateway.frames.owner.fields;
  const read = (owner: PhoneOwner) => JSON.parse(buildOwnerFrame(owner));
  assert.deepEqual(read({ isLinked: false }), { [gateway.frameField]: "owner", [field]: false });
  assert.deepEqual(read({ isLinked: true, accountEmail: null }), { [gateway.frameField]: "owner", [field]: true });
  assert.deepEqual(read({ isLinked: true, accountEmail: "owner@example.com" }), { [gateway.frameField]: "owner", [field]: true, [OWNER_ACCOUNT_FIELD]: "owner@example.com" });
});

test("a request with a body of bytes carries exactly the fields and the optional fields in the protocol file, and the bytes follow as a binary frame", () => {
  const [head, body] = buildRequestFrames(REQUEST_ID, "POST", "/u/t", {}, new Uint8Array([1, 2, 3]));
  const sent = JSON.parse(head as string) as Record<string, unknown>;
  const pinned = gateway.frames.req;
  assert.deepEqual(toSorted(Object.keys(sent).filter((name) => name !== gateway.frameField)), toSorted([...pinned.fields, ...(pinned.optionalFields ?? [])]));
  assert.equal(sent[BODY_BYTES_FIELD], 3);
  assert.equal(sent.body, "");
  assert.deepEqual([...(body as Uint8Array).subarray(BINARY_HEADER_BYTES)], [1, 2, 3]);
});

test("the optional frame fields in the protocol file are exactly the byte count of a request body, the failure of a reply, the account of a phone and the promise to say when a connection is ready", () => {
  assert.deepEqual(toSorted(Object.values(gateway.frames).flatMap((frame) => frame.optionalFields ?? [])), toSorted([BODY_BYTES_FIELD, END_FAILED_FIELD, "account", ROUTE_READY_FIELD]));
  assert.deepEqual(gateway.frames.owner.optionalFields, ["account"]);
  assert.deepEqual(gateway.frames.route.optionalFields, [ROUTE_READY_FIELD]);
  assert.deepEqual(gateway.frames.req.optionalFields, [BODY_BYTES_FIELD]);
  assert.deepEqual(gateway.frames.end.optionalFields, [END_FAILED_FIELD]);
});

test("the failure of a reply is a field that, when present, is true, and no other frame has such a rule", () => {
  assert.deepEqual(gateway.frames.end.optionalFieldValues, { [END_FAILED_FIELD]: true });
  assert.deepEqual(Object.keys(gateway.frames).filter((type) => gateway.frames[type].optionalFieldValues !== undefined), ["end"]);
});

test("an end frame with its optional field is read as a failed reply, and without it as a whole one", () => {
  const end = { [gateway.frameField]: "end", id: REQUEST_ID };
  const [failed] = Object.values(gateway.frames.end.optionalFieldValues!);
  assert.deepEqual(parseGatewayReply(JSON.stringify(end)), { kind: "reply", frame: { t: "end", id: REQUEST_ID, isFailed: false } });
  assert.deepEqual(parseGatewayReply(JSON.stringify({ ...end, [END_FAILED_FIELD]: failed })), { kind: "reply", frame: { t: "end", id: REQUEST_ID, isFailed: true } });
});

test("an end frame whose optional field holds any value but the pinned one is not a reply frame", () => {
  for (const value of [false, "true", 1, 0, null, {}, []]) {
    assert.deepEqual(parseGatewayReply(JSON.stringify({ [gateway.frameField]: "end", id: REQUEST_ID, [END_FAILED_FIELD]: value })), { kind: "not-gateway" }, JSON.stringify(value));
  }
});

test("the binary frame kinds the relay speaks are exactly those in the protocol file, with the sender each has", () => {
  const { kinds, kindBytes, idBytes } = gateway.binaryFrames;
  assert.equal(kindBytes + idBytes, BINARY_HEADER_BYTES);
  assert.deepEqual(kinds.requestBody, { from: "relay", code: BinaryKind.RequestBody });
  assert.deepEqual(kinds.replyBody, { from: "phone", code: BinaryKind.ReplyBody });
  assert.deepEqual(Object.keys(kinds).sort(), ["replyBody", "requestBody"]);
});

test("the largest request body the relay passes on is the one in the protocol file", () => {
  assert.equal(MAX_BODY, gateway.requestBodyMaxBytes);
});

test("the megabyte and the upload limit sentence the relay states are the ones in the protocol file", () => {
  assert.equal(BYTES_PER_MB, gateway.bytesPerMegabyte);
  assert.equal(UPLOAD_LIMIT_TEMPLATE, gateway.uploadLimitText);
  assert.equal(buildUploadLimitText(gateway.requestBodyMaxBytes), gateway.uploadLimitText.replace("{mb}", String(Math.floor(gateway.requestBodyMaxBytes / gateway.bytesPerMegabyte))));
});

test("the relay reads the frames the protocol file says the phone sends, by exactly their fields", () => {
  for (const type of listFrameTypesFrom("phone")) {
    const whole = parseGatewayReply(buildPhoneFrameWithout(type, null));
    assert.equal(whole.kind === "reply" ? whole.frame.t : whole.kind, type, `the ${type} frame`);
    for (const field of gateway.frames[type].fields) {
      assert.equal(parseGatewayReply(buildPhoneFrameWithout(type, field)).kind, "not-gateway", `the ${type} frame without ${field}`);
    }
  }
});

test("the window of reply bytes a phone may send before it needs credit is the one in the protocol file, and a credit is from one byte to a window", () => {
  assert.equal(REPLY_WINDOW_BYTES, gateway.replyWindowBytes);
  const credit = (bytes: unknown) => parseRequestFrameFor(JSON.stringify({ [gateway.frameField]: "credit", id: REQUEST_ID, bytes }), REQUEST_ID);
  assert.deepEqual(credit(1), { kind: "credit", bytes: 1 });
  assert.deepEqual(credit(gateway.replyWindowBytes), { kind: "credit", bytes: gateway.replyWindowBytes });
  assert.deepEqual(credit(gateway.replyWindowBytes + 1), { kind: "wrong" });
  assert.deepEqual(credit(0), { kind: "wrong" });
});

test("the usage limit names are exactly those in the protocol file", () => {
  assert.deepEqual(toSorted(Object.values(FairUseLimit)), toSorted(gateway.usageLimits));
});

test("the request headers a request frame carries are exactly those in the protocol file", () => {
  const offered = new Headers([...new Set([...gateway.requestHeaders, ...FORWARDED_REQUEST_HEADERS])].map((name) => [name, "x"]));
  const [frame] = buildRequestFrames(REQUEST_ID, "POST", "/mcp", buildForwardedHeaders(offered, "Bearer phone-token"), "{}");
  const sent = (JSON.parse(frame as string) as { headers: Record<string, string> }).headers;
  assert.deepEqual(toSorted(Object.keys(sent)), toSorted(gateway.requestHeaders));
  assert.equal(sent[REQUEST_LENGTH_HEADER], "2");
});

test("the relay calls exactly the routes in the protocol file on a linked phone", async () => {
  const { env, phone, sockets } = await buildWorld(undefined, "{}");
  env.RELAY_NARROW_KEY = (await makeNarrowTestKeys()).privateKeyText;
  await linkOwnerPhone(env);
  sockets.push({ readyState: WebSocket.OPEN });
  phone.frames.length = 0;
  const owner = { Cookie: await ownerCookie() };
  const { signedIn } = await import("../support/set-world.ts");
  const world = await signedIn(1);
  await world.exec("work-phone");
  const connectedFrames = [...world.frames];
  await world.exchange(await world.approveAll([connectedFrames[0].id]));
  const fileRouted = `${phoneId}.${await buildRouteTag(phoneId, routeKey)}.phone-token`;
  const requests = [
    new Request(`${GATEWAY_ORIGIN}${ApiPath.PhoneActivity}?phone=${phoneId}`, { headers: owner }),
    new Request(`${GATEWAY_ORIGIN}${ApiPath.PhoneConnections}?phone=${phoneId}`, { headers: owner }),
    new Request(GATEWAY_ORIGIN + ApiPath.Pause, { method: "POST", headers: { ...owner, Origin: GATEWAY_ORIGIN, "Content-Type": "application/json" }, body: JSON.stringify({ phoneId, ref: null }) }),
  ];
  for (const request of requests) await worker.fetch(request, env as never);
  for (const route of gateway.phoneRoutes.filter((call) => call.path.includes("{token}"))) {
    const path = route.path.replace("{token}", fileRouted).replace("{name?}", "NAME");
    await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`, { method: route.method, ...(route.method === "GET" ? {} : { body: "x" }) }), env as never);
  }
  const reached = [...phone.frames, ...world.frames.map(f => f.frame)].map((frame) => ({ method: frame.method, path: frame.path.split("?")[0].replace("/phone-token", "/{token}").replace("/NAME", "/{name?}") }));
  assert.deepEqual([...new Set(toCallNames(reached))], toCallNames(gateway.phoneRoutes));
});

const PHONE_CONTROL_ROUTES: ControlRoute[] = ["enrol", "phone", "phone-delete", "phone-link-code"];

test("each call the protocol file says the phone makes reaches its own phone route, and together they reach every one", () => {
  const reached = control.phoneCalls.map((call) => parseControlRoute(call.path, call.method));
  assert.deepEqual([...reached].sort(), [...PHONE_CONTROL_ROUTES].sort());
});

test("deleting a phone's address closes its socket with the code in the protocol file", async () => {
  const secret = "a".repeat(64);
  const closed: number[] = [];
  const socket = { send: () => {}, close: (code: number) => { closed.push(code); } };
  const f = fixture({ id: phoneId, auth: { secretHash: await sha256Hex(secret), created: 1 } }, [socket]);
  assert.equal(await new PhoneDO(f.ctx, {} as never).deletePhone(secret), true);
  assert.deepEqual(closed, [control.deletedCloseCode]);
});

test("the headers the relay reads from the phone's socket are exactly those in the protocol file", () => {
  assert.deepEqual(Object.values(PhoneSocketHeader).sort(), [...control.phoneSocketHeaders].sort());
});

test("the narrowing kinds and the signed fields the relay sends are exactly those in the protocol file", async () => {
  assert.deepEqual(toSorted(Object.values(NarrowKind)), toSorted(narrowing.kinds));
  const signing = await parseNarrowSigningKey({ RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText });
  assert.ok(signing.kind === "key");
  const signed = await signNarrowCommand(signing.key, phoneId, 1, { kind: NarrowKind.Pause });
  assert.deepEqual(toSorted(Object.keys(signed)), toSorted(narrowing.fields));
});

test("the relay reads each narrowing result in the protocol file from its result field", () => {
  for (const result of narrowing.results) assert.equal(parseNarrowResult(JSON.stringify({ [narrowing.resultField]: result })), result);
});

test("each update feed call in the protocol file reaches its own route, and together they reach all", () => {
  const build = 61;
  const reached = updates.phoneCalls.map((call) => parseControlRoute(call.path.replace("{build}", String(build)).replace("{slot}", "offline1"), call.method));
  assert.deepEqual([...reached].sort(), ["updates-apk", "updates-feed", "updates-runtime", "updates-sandbox"]);
  assert.deepEqual(
    toSorted(updates.phoneCalls.map((call) => call.path.replace("{build}", String(build)).replace("{slot}", "offline1"))),
    toSorted([UPDATE_FEED_PATH, `${UPDATE_APK_PATH_PREFIX}${build}`, `${UPDATE_RUNTIME_PATH_PREFIX}${build}`, `${UPDATE_SANDBOX_PATH_PREFIX}offline1/${build}`]),
  );
  assert.equal(parseUpdateBuild(String(build)), build);
});

test("the update feed's objects, fields, error and limits are those in the protocol file", () => {
  assert.equal(UPDATE_FEED_OBJECT, updates.feedObject);
  assert.equal(buildApkObjectName(61), updates.apkObject.replace("{build}", "61"));
  assert.equal(buildRuntimeApkObjectName(61), updates.runtimeApkObject.replace("{build}", "61"));
  assert.equal(buildSandboxApkObjectName("offline1", 61), updates.sandboxApkObject.replace("{slot}", "offline1").replace("{build}", "61"));
  assert.deepEqual(toSorted(SANDBOX_APK_FIELDS), toSorted(updates.sandboxApkFields));
  assert.deepEqual(toSorted(UPDATE_FEED_FIELDS), toSorted(updates.feedFields));
  assert.equal(NO_FEED_ERROR, updates.noFeedError);
  assert.deepEqual([MAX_BUILD, MAX_APK_BYTES, MAX_NOTES, MAX_NOTE_CHARS], [updates.maxBuild, updates.maxApkBytes, updates.maxNotes, updates.maxNoteChars]);
});

test("the push-wake routes, platform headers, token fields, APNs settings and timings match the protocol file", () => {
  const routes = pushWake.phoneCalls.map((call) => parseControlRoute(call.path, call.method));
  assert.deepEqual([...routes].sort(), ["phone-activity-token-delete", "phone-activity-token-put", "phone-push-token-delete", "phone-push-token-put"]);
  assert.deepEqual(pushWake.phoneCalls.map(call => call.path), [PUSH_TOKEN_PATH, PUSH_TOKEN_PATH, ACTIVITY_TOKEN_PATH, ACTIVITY_TOKEN_PATH]);
  assert.deepEqual(ACTIVITY_TOKEN_FIELDS, pushWake.activityTokenFields);
  assert.equal(ACTIVITY_GRACE_MS, pushWake.activityGraceMs);
  assert.equal(PLATFORM_HEADER, pushWake.platformHeader);
  assert.deepEqual(toSorted(PLATFORMS), toSorted(pushWake.platforms));
  assert.deepEqual(toSorted(PUSH_TOKEN_FIELDS), toSorted(pushWake.tokenFields));
  assert.deepEqual(toSorted(Object.values(ApnsEnvironment)), toSorted(pushWake.apnsEnvironments));
  assert.deepEqual(APNS_PAYLOAD_FIELDS, pushWake.payloadFields);
  assert.deepEqual(toSorted(Object.values(WakeKind)), toSorted(pushWake.wakeKinds));
  assert.deepEqual([WAKE_TIMEOUT_MS, SILENT_GRACE_MS, WAKE_DEBOUNCE_MS], [pushWake.wakeTimeoutMs, pushWake.silentGraceMs, pushWake.wakeDebounceMs]);
});
