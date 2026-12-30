import { test } from "node:test";
import assert from "node:assert/strict";
import { experimental_readRawConfig } from "wrangler";
import { expectedAnswer, type SurfaceAnswer } from "./surface-answers.ts";
import { untouchable, worker } from "../support/gateway-world.ts";

const { rawConfig } = experimental_readRawConfig({ config: new URL("../../wrangler.production.toml", import.meta.url).pathname });
const DEPLOYED = { ...rawConfig.vars } as Record<string, string>;
const SECRETS = { GATEWAY_ROUTE_KEY: "route-key" };
const SETUPS = [
  { ...DEPLOYED, ...SECRETS },
  { ...DEPLOYED },
  { ...DEPLOYED, ...SECRETS, SITE_ENABLED: "true" },
  { ...DEPLOYED, SITE_ENABLED: "true" },
];
const HOSTS = ["api.receptorrelay.com", "mcp.receptorrelay.com", "receptorrelay.com", "receptor.sh", "www.receptor.sh", "mcp.receptor.sh", "MCP.receptor.sh:443"];
const PATHS = ["/", "/?x=1", "/pricing", "/terms", "/privacy", "/privacy/", "/v1/billing/webhook/paddle", "/v1/billing/webhook/stripe",
  "/v1/billing/paddle", "/v1/version", "/v1/other", "/v1/enrol", "/v1/phone", "/v1/phone/link-code", "/v1/phone/agents", "/activity", "/usage", "/signin?next=%2F", "/signin", "/link",
  "/mcp", "/narrow", "/authorize", "/register", "/token", "/.well-known/oauth-authorization-server", "/.well-known/oauth-protected-resource", "/favicon.ico"];
const METHODS = ["GET", "HEAD", "POST", "PUT"];
const PHONE_HOST = "0123456789ab.receptorrelay.com";
const PHONE_PATHS = [...PATHS, "/u/file", "/u/file/name"];
const OVERSIZE_BYTES = String(200 * 1024 * 1024);
const NONCE = /nonce(-|=")[0-9a-f]{32}/g;

function withoutNonce(text: string): string {
  return text.replace(NONCE, "nonce$1");
}

const OBJECTS = { PHONE: untouchable("PHONE"), OWNER: untouchable("OWNER"), LINK_CODES: untouchable("LINK_CODES") };

async function buildAnswer(env: Record<string, unknown>, method: string, host: string, path: string, headers: Record<string, string>): Promise<SurfaceAnswer> {
  const body = method === "POST" || method === "PUT" ? "{}" : undefined;
  const res = await worker.fetch(new Request(`https://${host}${path}`, { method, body, headers: { "Paddle-Signature": "ts=1;h1=00", ...headers } }), env as never);
  return [res.status, [...res.headers].sort().map(([name, value]) => [name, withoutNonce(value)]), withoutNonce(await res.text())];
}

async function checkAnswers(): Promise<void> {
  let cases = 0;
  for (const setup of SETUPS) {
    const env = { ...setup, ...OBJECTS };
    async function check(method: string, host: string, path: string, headers: Record<string, string> = {}) {
      const expected = expectedAnswer(setup, method, host, path);
      const actual = await buildAnswer(env, method, host, path, headers);
      assert.deepEqual(actual, expected, JSON.stringify({ method, host, path, gateway: !!setup.GATEWAY_ROUTE_KEY, site: setup.SITE_ENABLED }));
      cases++;
    }
    for (const host of HOSTS) for (const path of PATHS) for (const method of METHODS) await check(method, host, path);
    for (const path of PHONE_PATHS) for (const method of METHODS) await check(method, PHONE_HOST, path, { "Content-Length": OVERSIZE_BYTES });
  }
  assert.equal(cases, 3616);
}

async function withNoOutboundCalls(run: () => Promise<void>): Promise<string[]> {
  const calls: string[] = [];
  const original = globalThis.fetch;
  globalThis.fetch = (async (url: unknown) => { calls.push(String(url)); return new Response("synthetic failure", { status: 503 }); }) as typeof globalThis.fetch;
  try { await run(); } finally { globalThis.fetch = original; }
  return calls;
}

test("in every deployed setup, every host, path and method returns the expected response, with no object reached and no outbound call", async () => {
  assert.deepEqual(await withNoOutboundCalls(checkAnswers), []);
});

test("only the gateway with its route key answers MCP requests", async () => {
  const ask = async (env: Record<string, string>, host: string) => (await worker.fetch(new Request(`https://${host}/mcp`, { method: "POST", body: "{}" }), { ...env, ...OBJECTS } as never)).status;
  assert.equal(await ask(SETUPS[0], "mcp.receptor.sh"), 401);
  assert.equal(await ask(SETUPS[1], "mcp.receptor.sh"), 404);
  for (const setup of SETUPS) for (const host of ["receptor.sh", "www.receptor.sh", "mcp.receptorrelay.com", PHONE_HOST]) assert.equal(await ask(setup, host), 404, host);
});
