import { buildPkceChallenge } from "../../src/shared/logic.ts";
import { FairUseLimit } from "../../src/usage/limits.ts";
import assert from "node:assert/strict";
import { AgentSetDO, fixture, OwnerDO } from "./durable-objects.ts";
import { buildWorld, type Frame, namespace, ownerCookie, RedirectingPhone, worker } from "./gateway-world.ts";
import { GATEWAY_ORIGIN as origin } from "./owner-jwt.ts";
import { createSetKey } from "../../src/sets/set-seal.ts";
import { buildPhoneSeen } from "../../src/phone/phone-status.ts";
import { ApiPath } from "../../src/api/owner-api.ts";
import type { ApprovalCheckReply } from "../../src/approval/approval-contract.ts";

export const OWNER = "user_owner1";
export const ids = ["000000000001", "000000000002", "000000000003"];
const redirect = "https://client.example/callback";
const client = "https://client.example/client.json";
const verifier = "v".repeat(64);

export async function setWorld(phones = ids) {
  const { env } = await buildWorld();
  const state = { successor: "", tokenStatus: 200, named: true, lastSeenMs: null as number | null, refusal: "", pairingClosed: false, cut: false, isJson: false, isWaiting: false, matchNumber: "42", report: false as boolean | undefined, status: 200, headers: {} as Record<string, string>, padding: "", refs: {} as Record<string, string>, answers: [] as string[], expires: 900, offline: new Set<string>(), over: false };
  const frames: { id: string; frame: Frame }[] = [];
  const asked: string[] = [];
  const endings: { id: string; ref: string; kind: string }[] = [];
  const locations = new Map<string, string>();
  const stores = new Map<string, ReturnType<typeof fixture>>();
  const secret = createSetKey();
  env.DEVICE_SET_KEY = secret;
  env.AGENT_SET = namespace(name => {
    const db = fixture({}, [], name);
    stores.set(name, db);
    return new AgentSetDO(db.ctx, env);
  });
  const choices = new Map<string, { deviceName: string; hidden: boolean }>();
  env.OWNER = namespace((name) => {
    const owner = new OwnerDO(fixture({ phones: name === OWNER ? phones : [] }, [], name).ctx, env);
    return Object.assign(owner, { admitToolCall: () => ({ tier: "free", state: state.over ? { kind: "over", limit: FairUseLimit.RequestsPerDay, retryAfterSeconds: 5 } : { kind: "within" } }) });
  });
  env.PHONE = namespace(id => ({
    savePickerChoice: (_account: string, deviceName: string, hidden: boolean) => !!choices.set(id, { deviceName, hidden }),
    releaseOwner: () => true,
    releaseRevokedOwner: () => {},
    queueEnding: (ref: string, kind: string) => { endings.push({ id, ref, kind }); return true; },
    queueOwnerEnding: (_account: string, ref: string, kind: string) => { endings.push({ id, ref, kind }); return true; },
    waitForEnding: () => state.offline.has(id) ? "offline" : "done",
    tellAppReady: async () => { if (state.offline.has(id)) throw new Error("The phone could not be asked"); asked.push(id); },
    issueNarrowSeq: () => ({ kind: "seq", seq: 12345 }),
    findPhoneStatus: (_account: string, picker: boolean) => {
      const headers = new Headers();
      if (id === ids[1]) headers.set("receptor-platform", "ios");
      const { platform } = buildPhoneSeen(headers, 0);
      return { platform, lastSeenMs: state.lastSeenMs, deviceName: id === ids[0] ? "Work phone" : id === ids[1] ? "Tablet" : id === ids[2] ? "Old" : "Studio", isConnected: !state.offline.has(id), ...(picker && choices.get(id)) };
    },
    supportsNamedApprovals: () => state.named,
    recordOfflineCall: () => {},
    recordOverLimitCall: () => {},
    listConnectionRecords: () => [],
    supportsDeviceSets: () => id !== ids[2] && !state.offline.has(id),
    fetch: async (url: string) => {
      const account = new URL(url).searchParams.get("account");
      const purpose = new URL(url).searchParams.get("purpose");
      assert.ok(purpose === "device-set" || purpose === "file-link" || purpose === "narrow");
      const phone = new class extends RedirectingPhone {
        protected replyTo(frame: Frame) {
          assert.equal(account, "user_owner1");
          frames.push({ id, frame });
          const target = new URL(frame.path, origin);
          const head = { t: "head", id: frame.id, status: 200, headers: {} };
          const chunk = (data: string) => ({ t: "chunk", id: frame.id, data });
          const replyJson = (value: object) => [{ ...head, headers: { "content-type": "application/json" } }, chunk(JSON.stringify(value))];
          const replyWaiting = () => state.isJson ? replyJson({ status: "waiting", id: "abc", matchNumber: state.matchNumber })
            : [head, chunk(`<meta http-equiv="refresh" content="1;url=/authorize/wait?id=abc"><main><h1>Approve on your phone</h1><p><b>Claude</b> wants to connect.</p><p>Choose this number on your phone.</p><p class="match">${state.matchNumber}</p></main>`)];
          if (target.pathname === "/narrow") return [head, chunk(JSON.stringify({ result: "applied" }))];
          if (target.pathname.startsWith("/f/")) return [head, chunk("source bytes")];
          if (target.pathname === "/authorize") {
            if (state.isJson) assert.equal(frame.headers.accept, "application/json");
            if (state.refusal) return [{ ...head, status: 400, headers: { "x-receptor-refusal": state.refusal } }];
            if (state.pairingClosed) return [{ ...head, status: 400 }, chunk("Open Receptor on your phone and tap Connect an agent, then try again.")];
            locations.set(id, redirect + "?" + new URLSearchParams({ code: "private-" + id, state: target.searchParams.get("state")!, iss: origin }));
            return replyWaiting();
          }
          if (target.pathname === "/authorize/wait") {
            if (state.isWaiting) return replyWaiting();
            const location = locations.get(id);
            return state.isJson ? replyJson({ status: "answered", location, padding: state.padding }) : [{ ...head, status: 302, headers: { location } }];
          }
          if (target.pathname === "/mcp") return [{ ...head, status: state.status, headers: state.headers }, chunk(state.answers.shift() ?? "phone response"),
            { t: "end", id: frame.id, readUntrusted: state.report, failed: state.cut || undefined }];
          assert.equal(frame.path, "/token");
          if (state.tokenStatus !== 200) return [{ ...head, status: state.tokenStatus }, chunk(JSON.stringify({ error: "invalid_grant", padding: state.padding }))];
          return [head, chunk(JSON.stringify({ connection_ref: state.refs[id] ?? "agent" + id, access_token: "access-" + id, refresh_token: state.successor || "refresh-" + id, expires_in: state.expires, padding: state.padding }))];
        }
      }("");
      return { status: 101, webSocket: phone };
    },
  }));
  let cookie = await ownerCookie();
  const get = async (path: string, body?: URLSearchParams | string, from = origin) => {
    const type = typeof body === "string" ? { "Content-Type": "application/json" } : undefined;
    const response = await worker.fetch(new Request(origin + path, { method: body ? "POST" : "GET", body, headers: { Cookie: cookie, Origin: from, ...type } }), env);
    const next = response.headers.get("set-cookie");
    if (next) {
      const key = next.split("=")[0];
      cookie = [...cookie.split("; ").filter(c => !c.startsWith(key + "=")), next.split(";")[0]].join("; ");
    }
    return response;
  };
  const start = "/authorize?" + new URLSearchParams({ response_type: "code", client_id: client, redirect_uri: redirect,
    code_challenge: await buildPkceChallenge(verifier), code_challenge_method: "S256", state: "outer" });
  async function begin(order = ids.slice(0, 2)) {
    const response = await get(start, new URLSearchParams(order.map(id => ["phone", id])));
    assert.equal(response.status, 303);
    return response.headers.get("location")!;
  }
  function press(step: string, action: string, phones: string[] = []) {
    const nonce = new URL(step, origin).searchParams.get("device_set")!;
    return get("/authorize/wait", new URLSearchParams([["step", nonce], ["action", action], ...phones.map(id => ["phone", id])]));
  }
  async function check(step: string): Promise<ApprovalCheckReply> {
    const response = await get(ApiPath.CheckApproval, JSON.stringify({ step: new URL(step, origin).searchParams.get("device_set") }));
    assert.equal(response.status, 200);
    return response.json();
  }
  async function moveOn(step: string) {
    const reply = await check(step);
    if (reply.kind === "waiting") throw new Error("The step is still waiting");
    const page = await (await get(reply.location)).text();
    if (!page.includes("data-finish")) return reply.location;
    const back = /href="([^"]+)" data-return/.exec(await (await press(reply.location, "finish")).text());
    if (back === null) throw new Error("The sign-in did not finish");
    return back[1].replaceAll("&amp;", "&");
  }
  function readCode(callback: string) {
    const back = new URL(callback);
    assert.equal(back.searchParams.get("state"), "outer");
    return back.searchParams.get("code")!;
  }
  async function finish(step: string) {
    const page = await (await press(step, "finish")).text();
    return readCode(/href="([^"]+)" data-return/.exec(page)![1].replaceAll("&amp;", "&"));
  }
  async function approveAll(order = ids.slice(0, 2)) {
    let step = await begin(order);
    while (step.startsWith("/")) step = await moveOn(step);
    return readCode(step);
  }
  function exchange(code: string, extra = {}) {
    return worker.fetch(new Request(origin + "/token", { method: "POST", body: new URLSearchParams({
      grant_type: "authorization_code", client_id: client, redirect_uri: redirect, code_verifier: verifier, code, ...extra,
    }) }), env);
  }
  return { env, state, frames, endings, asked, locations, stores, secret, start, get, begin, press, check, moveOn, finish, readCode, approveAll, exchange };
}

export async function signedIn(count = 2, expires = 900, phones = ids) {
  const world = await setWorld(phones);
  world.state.expires = expires;
  const { approveAll, exchange, env, frames, endings } = world;
  const tokens = await (await exchange(await approveAll(ids.slice(0, count)))).json();
  frames.length = 0;
  endings.length = 0;
  function mcp(body: string, headers = {}, signal?: AbortSignal, ctx?: Pick<ExecutionContext, "waitUntil">, path = "/mcp") {
    return worker.fetch(new Request(origin + path, { method: "POST", headers: {
      Authorization: "Bearer " + tokens.access_token, "Content-Type": "application/json", ...headers,
    }, body, signal }), env, ctx as ExecutionContext);
  }
  function send(method: string, params = {}, headers = {}) {
    return mcp(JSON.stringify({ jsonrpc: "2.0", id: 3, method, params }), headers);
  }
  function exec(device: unknown, cmd = "pwd", headers = {}) {
    return send("tools/call", { name: "exec", arguments: { device, cmd } }, headers);
  }
  return { ...world, mcp, send, exec, tokens };
}
