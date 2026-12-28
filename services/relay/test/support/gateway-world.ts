import { fixture, LinkCodesDO, OwnerDO, PhoneDO } from "./durable-objects.ts";
import { toWireData } from "./wire-data.ts";
import { sha256Hex } from "../../src/shared/logic.ts";
import { GATEWAY_ORIGIN, ISSUER, JWKS_URL } from "./owner-jwt.ts";
import { SESSION_COOKIE, SESSION_SECONDS, signSession } from "../../src/owner/relay-session.ts";
import type { ClerkState } from "../../src/owner/clerk-status.ts";
import { fakeAssets } from "./fake-assets.ts";
import { FakeRateLimit } from "./fake-rate-limit.ts";

export const { default: worker } = await import("../../src/hosted/index.ts");
export const { default: selfHosted, OwnerDO: SelfHostedOwner } = await import("../../src/index.ts");

export const routeKey = "test-route-key";
export const phoneId = "0123456789ab";
export const phoneSecret = "ab".repeat(32);
export const publishableKey = "pk_test_synthetic";

export interface Frame { id: string; method: string; path: string; headers: Record<string, string>; body: string; bodyBytes?: number }

export class RedirectingPhone {
  frames: Frame[] = [];
  binaryFrames: Uint8Array[] = [];
  protected listeners: Record<string, ((event: { data: unknown }) => void)[]> = {};
  constructor(private readonly location: string, private readonly json: string | null = null) {}
  accept() {}
  close() {}
  addEventListener(type: string, listener: (event: { data: unknown }) => void) { (this.listeners[type] ??= []).push(listener); }
  protected replyTo(frame: Frame): unknown[] {
    return this.json === null
      ? [{ t: "head", id: frame.id, status: 302, headers: { location: this.location } }]
      : [{ t: "head", id: frame.id, status: 200, headers: { "content-type": "application/json" } }, { t: "chunk", id: frame.id, data: this.json }];
  }
  send(sent: string | Uint8Array) {
    if (typeof sent !== "string") return void this.binaryFrames.push(sent);
    const frame = JSON.parse(sent) as Frame;
    this.frames.push(frame);
    const replies = this.replyTo(frame);
    queueMicrotask(() => {
      for (const reply of [...replies, { t: "end", id: frame.id }]) {
        for (const l of this.listeners.message ?? []) l({ data: toWireData(reply) });
      }
    });
  }
}

export function namespace<T>(build: (name: string) => T, reached: string[] = []) {
  const made = new Map<string, T>();
  return {
    idFromName: (name: string) => { reached.push(name); return name; },
    get: (name: string) => { if (!made.has(name)) made.set(name, build(name)); return made.get(name)!; },
  };
}

export async function buildWorld(
  phoneLocation = "https://client.example/cb?code=phone-code&state=s1&iss=https%3A%2F%2Fmcp.gateway.test", phoneJson: string | null = null,
  phone: RedirectingPhone = new RedirectingPhone(phoneLocation, phoneJson),
) {
  const reached: string[] = [];
  const owners = new Map<string, ReturnType<typeof fixture>>();
  const sockets: unknown[] = [];
  const phoneRows = fixture({ id: phoneId, auth: { secretHash: await sha256Hex(phoneSecret), host: `${phoneId}.example.test`, created: 1 } }, sockets);
  const env: Record<string, unknown> = {
    ZONE: "example.test", CONTROL_LABEL: "api",
    GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: routeKey,
    CLERK_ISSUER: ISSUER, CLERK_JWKS_URL: JWKS_URL, CLERK_PUBLISHABLE_KEY: publishableKey,
    FILE_LINK_LIMITER: new FakeRateLimit(Number.MAX_SAFE_INTEGER), ASSETS: fakeAssets,
  };
  env.LINK_CODES = namespace(() => new LinkCodesDO(fixture({}).ctx, env));
  const linkCodes = env.LINK_CODES as ReturnType<typeof namespace<InstanceType<typeof LinkCodesDO>>>;
  env.OWNER = namespace((name) => { const f = fixture({}, [], name); owners.set(name, f); return new OwnerDO(f.ctx, env); });
  const opened: string[] = [];
  env.PHONE = namespace(() => Object.assign(new PhoneDO(phoneRows.ctx, env), {
    fetch: async (url: string) => { opened.push(url); return openAsPhoneObject(url, phoneRows.rows.get("owner"), phone); },
  }), reached);
  return { env, phone, reached, owners, phoneRows, sockets, linkCodes, opened };
}

function openAsPhoneObject(url: string, owner: unknown, phone: RedirectingPhone) {
  const account = new URL(url).searchParams.get("account");
  if (typeof owner !== "string" || (account !== null && account !== owner)) return new Response("Not linked", { status: 403 });
  return { status: 101, webSocket: phone };
}

export function untouchable(name: string) {
  return { idFromName: () => { throw new Error(`${name} reached`); }, get: () => { throw new Error(`${name} reached`); } };
}

export async function changeClerkState(env: Record<string, unknown>, account: string, state: ClerkState, timestamp: number): Promise<void> {
  await (env.OWNER as { get: (name: string) => InstanceType<typeof OwnerDO> }).get(account).applyClerkChange(account, state, timestamp);
}

export async function ownerCookie(sub = "user_owner1", { label = null as string | null, origin = GATEWAY_ORIGIN, issuedAtMs = Date.now(), signingKey = routeKey } = {}): Promise<string> {
  const signer = { signingKey, proof: JSON.stringify(["clerk", ISSUER]) };
  return `${SESSION_COOKIE}=${await signSession(signer, origin, { accountId: sub, accountLabel: label, issuedAtMs }, SESSION_SECONDS)}`;
}

export async function requestLinkCode(env: Record<string, unknown>): Promise<Response> {
  return worker.fetch(new Request("https://api.example.test/v1/phone/link-code", { method: "POST", headers: { Authorization: `Bearer ${phoneId}.${phoneSecret}` } }), env as never);
}

export async function postLink(env: Record<string, unknown>, code: string, cookie: string, origin = GATEWAY_ORIGIN, extra: Record<string, string> = {}): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}/link`, {
    method: "POST",
    headers: { Cookie: cookie, Origin: origin, "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ code, ...extra }).toString(),
  }), env as never);
}

export async function linkOwnerPhone(env: Record<string, unknown>): Promise<void> {
  const { code } = await (await requestLinkCode(env)).json() as { code: string };
  await postLink(env, code, await ownerCookie());
}
