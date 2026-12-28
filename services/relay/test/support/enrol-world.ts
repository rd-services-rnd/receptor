import assert from "node:assert/strict";
import { createHash, randomBytes } from "node:crypto";
import { fixture, OwnerDO, PhoneDO } from "./durable-objects.ts";
import { GATEWAY_ORIGIN, ISSUER, JWKS_URL } from "./owner-jwt.ts";
import { namespace, ownerCookie, publishableKey, routeKey, worker } from "./gateway-world.ts";
import { makeNarrowTestKeys } from "./narrow-keys.ts";

export const keys = await makeNarrowTestKeys();
export const OWNER_EMAIL = "owner@example.com";
export function buildEnrolWorld() {
  const owners = new Map<string, ReturnType<typeof fixture>>();
  const phones = new Map<string, ReturnType<typeof fixture>>();
  const env: Record<string, unknown> = {
    ZONE: "example.test", CONTROL_LABEL: "api",
    RELAY_NARROW_KEY: keys.privateKeyText,
    GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: routeKey,
    CLERK_ISSUER: ISSUER, CLERK_JWKS_URL: JWKS_URL, CLERK_PUBLISHABLE_KEY: publishableKey,
  };
  env.OWNER = namespace((name) => { const f = fixture({}); owners.set(name, f); return new OwnerDO(f.ctx, env); });
  env.PHONE = namespace((name) => {
    const f = fixture({});
    phones.set(name, f);
    return new PhoneDO(f.ctx as never, env as never);
  });
  return { env, owners, phones };
}

export function enrolCookie(label: string | null = OWNER_EMAIL): Promise<string> {
  return ownerCookie("user_owner1", { label });
}

export function buildVerifier(): { verifier: string; challenge: string } {
  const verifier = randomBytes(32).toString("base64url");
  return { verifier, challenge: createHash("sha256").update(verifier).digest("base64url") };
}

export function askForGrant(env: Record<string, unknown>, challenge: string, cookie: string, link = "new"): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}/enrol?challenge=${challenge}`, {
    method: "POST", headers: { Cookie: cookie, Origin: GATEWAY_ORIGIN }, body: new URLSearchParams({ link }),
  }), env as never);
}

export async function readLink(page: Response): Promise<string> {
  const html = await page.text();
  const href = /href="(app\.receptor\.broker:\/\/enrol\?[^"]+)"/.exec(html)?.[1];
  assert.ok(href, "the page links back to the app");
  return href.replace(/&amp;/g, "&");
}

export async function readGrant(page: Response): Promise<string> {
  return new URL(await readLink(page)).searchParams.get("enrolGrant")!;
}

export function enrol(env: Record<string, unknown>, body: unknown): Promise<Response> {
  return worker.fetch(new Request("https://api.example.test/v1/enrol", { method: "POST", body: JSON.stringify(body) }), env as never);
}

export async function enrolPhone(env: Record<string, unknown>, link = "new"): Promise<string> {
  const { verifier, challenge } = buildVerifier();
  const grant = await readGrant(await askForGrant(env, challenge, await enrolCookie(), link));
  return (await (await enrol(env, { kind: "gateway", grant, verifier })).json() as { id: string }).id;
}
