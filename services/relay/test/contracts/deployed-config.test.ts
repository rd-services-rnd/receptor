import { parseAppleRevocationConfig } from "../../src/owner/apple-revocation.ts";
import { parseApnsConfig } from "../../src/phone/apns.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { basename } from "node:path";
import { experimental_readRawConfig } from "wrangler";
import { isGatewayConfigured, parseGatewayTarget } from "../../src/gateway/gateway-route.ts";
import { FILE_LINK_RATE_LIMIT_PERIOD_SECONDS } from "../../src/gateway/gateway-files.ts";
import { parseOwnerSignIn } from "../../src/owner/owner-session.ts";
import { PAID_TIERS, parsePaidLimits, Tier } from "../../src/usage/tier.ts";
import { parsePriceTiers } from "../../src/hosted/plans.ts";
import { CLIENT_FOLDER } from "../../client/bundler/build-client.ts";
import { parseCheckout } from "../../src/hosted/checkout.ts";
import { parseSiteTarget, parseSourceRepository } from "../../src/hosted/site-path.ts";

const CLERK_JWKS_PATH = "/.well-known/jwks.json";
const CLERK_PRODUCTION_KEY = /^pk_live_([A-Za-z0-9+/]+={0,2})$/;
const CLERK_DEVELOPMENT_KEY = /^pk_test_([A-Za-z0-9+/]+={0,2})$/;
const CLERK_NAMES = ["CLERK_ISSUER", "CLERK_JWKS_URL", "CLERK_PUBLISHABLE_KEY"];
const PLAN_LIMITS = {
  [Tier.Plus]: { requestsPerDay: 3_000, bytesPerMonth: 5_000_000_000 },
  [Tier.Pro]: { requestsPerDay: 20_000, bytesPerMonth: 25_000_000_000 },
};

const GRADLE_REPOSITORY = /^receptor\.repository=(\S+)$/m;
const WORKERS_PAID_CPU_LIMIT_MS = 30_000;

const { rawConfig } = experimental_readRawConfig({ config: new URL("../../wrangler.production.toml", import.meta.url).pathname });
const vars = { ...rawConfig.vars } as Record<string, string>;
const devVars = Object.fromEntries(
  readFileSync(new URL("../../.dev.vars.example", import.meta.url), "utf8").split("\n").filter((line) => line.length > 0).map((line) => [line.slice(0, line.indexOf("=")), line.slice(line.indexOf("=") + 1)]),
) as Record<string, string>;

function requireClerkValues(values: Record<string, string>, keyShape: RegExp): void {
  const issuer = new URL(values.CLERK_ISSUER);
  assert.equal(issuer.protocol, "https:");
  assert.equal(values.CLERK_ISSUER, issuer.origin);
  assert.equal(values.CLERK_JWKS_URL, `${values.CLERK_ISSUER}${CLERK_JWKS_PATH}`);
  const m = keyShape.exec(values.CLERK_PUBLISHABLE_KEY);
  assert.ok(m, `a key shaped like ${keyShape}`);
  assert.equal(atob(m[1]), `${issuer.host}$`);
  assert.deepEqual(parseOwnerSignIn(values), { issuer: values.CLERK_ISSUER, jwksUrl: values.CLERK_JWKS_URL, publishableKey: values.CLERK_PUBLISHABLE_KEY });
}
const repository = GRADLE_REPOSITORY.exec(readFileSync(new URL("../../../../apps/android/gradle.properties", import.meta.url), "utf8"))![1];

test("the deployed configuration serves the gateway and the dashboard on mcp.receptor.sh once the route key is set", () => {
  assert.equal(vars.GATEWAY_HOST, "mcp.receptor.sh");
  assert.equal(vars.DASHBOARD_HOST, undefined);
  assert.equal(isGatewayConfigured(vars), false);
  const withRouteKey = { ...vars, GATEWAY_ROUTE_KEY: "route-key" };
  assert.equal(isGatewayConfigured(withRouteKey), true);
  assert.deepEqual(parseGatewayTarget("mcp.receptor.sh", withRouteKey), {
    kind: "gateway", routeKey: "route-key", site: "gateway-and-dashboard", origin: "https://mcp.receptor.sh",
  });
  for (const host of [`mcp.${vars.ZONE}`, `${vars.CONTROL_LABEL}.${vars.ZONE}`, "receptor.sh", "www.receptor.sh"]) {
    assert.deepEqual(parseGatewayTarget(host, withRouteKey), { kind: "none" }, host);
  }
});

test("the deployed CPU limit is written out as the Workers Paid default of thirty seconds, so a change of plan can't tighten it", () => {
  assert.deepEqual(JSON.parse(JSON.stringify(rawConfig.limits)), { cpu_ms: WORKERS_PAID_CPU_LIMIT_MS });
});

test("the deployed custom domains are the control host and the gateway host only", () => {
  assert.deepEqual(JSON.parse(JSON.stringify(rawConfig.routes)), [
    { pattern: `${vars.CONTROL_LABEL}.${vars.ZONE}`, custom_domain: true },
    { pattern: vars.GATEWAY_HOST, custom_domain: true },
  ]);
});

test("the deployed Clerk values are the production instance, with no secret key", () => {
  requireClerkValues(vars, CLERK_PRODUCTION_KEY);
  assert.deepEqual(Object.keys(vars).filter((name) => name.startsWith("CLERK_")).sort(), CLERK_NAMES);
});

test("the local Clerk values are the development instance, with no secret key", () => {
  requireClerkValues(devVars, CLERK_DEVELOPMENT_KEY);
  assert.deepEqual(Object.keys(devVars).sort(), [...CLERK_NAMES].sort());
  assert.notEqual(devVars.CLERK_ISSUER, vars.CLERK_ISSUER);
});

test("the deployed limits for each paid plan are the approved ones", () => {
  for (const tier of PAID_TIERS) assert.deepEqual(parsePaidLimits(tier, vars), { kind: "set", limits: PLAN_LIMITS[tier] }, tier);
});

test("the deployed checkout is off, on the sandbox, with no Paddle token or price in the file", () => {
  assert.deepEqual(parsePriceTiers(vars), { kind: "unset" });
  assert.equal(vars.CHECKOUT_ENABLED, "false");
  assert.equal(vars.PADDLE_ENVIRONMENT, "sandbox");
  assert.deepEqual(Object.keys(vars).filter((name) => name.startsWith("PADDLE_")), ["PADDLE_ENVIRONMENT"]);
  assert.deepEqual(parseCheckout({ ...vars, GATEWAY_ROUTE_KEY: "route-key", BILLING_ACCOUNT_KEY: "account-key" }), { kind: "coming-soon" });
});

test("the deployed site pages are off, and the source link names the public repository", () => {
  assert.equal(vars.SITE_ENABLED, "false");
  for (const path of ["/pricing", "/terms", "/privacy"]) {
    assert.deepEqual(parseSiteTarget("GET", `mcp.${vars.ZONE}`, path, vars), { kind: "none" });
    assert.deepEqual(parseSiteTarget("GET", "receptor.sh", path, { ...vars, DASHBOARD_HOST: "receptor.sh" }), { kind: "none" });
  }
  assert.equal(parseSourceRepository(vars), `https://github.com/${repository}`);
});

test("the deployed Durable Objects are the phone, owner, link codes, agent set and APNs token", () => {
  assert.equal(vars.DEVICE_SET_KEY, undefined);
  const bindings = (rawConfig.durable_objects?.bindings ?? []).map((binding) => [binding.name, binding.class_name]);
  assert.deepEqual(bindings, [["PHONE", "PhoneDO"], ["OWNER", "OwnerDO"], ["LINK_CODES", "LinkCodesDO"], ["AGENT_SET", "AgentSetDO"], ["APNS_TOKEN", "ApnsTokenDO"]]);
  assert.deepEqual(rawConfig.migrations?.flatMap(({ new_sqlite_classes }) => new_sqlite_classes), bindings.map(([, name]) => name));
  assert.equal(rawConfig.migrations?.at(-1)?.tag, "v5");
});

test("the deployed rate limit allows 60 file link requests for each address in 60 seconds, the period a refused client is told to wait", () => {
  assert.deepEqual(JSON.parse(JSON.stringify(rawConfig.ratelimits)), [
    { name: "FILE_LINK_LIMITER", namespace_id: "5231", simple: { limit: 60, period: 60 } },
  ]);
  assert.equal(FILE_LINK_RATE_LIMIT_PERIOD_SECONDS, 60);
});

test("the deployed update bucket is receptor-updates, bound as UPDATES", () => {
  assert.deepEqual(JSON.parse(JSON.stringify(rawConfig.r2_buckets)), [{ binding: "UPDATES", bucket_name: "receptor-updates" }]);
});

test("the deployed logs hold only the relay's own lines, never request addresses, headers or query strings", () => {
  assert.deepEqual(JSON.parse(JSON.stringify(rawConfig.observability)), {
    enabled: true, redact_query_string: true, logs: { enabled: true, invocation_logs: false }, traces: { enabled: false },
  });
});

test("the deployed call totals go to receptor_relay_calls, and an independent relay has none", () => {
  assert.deepEqual(JSON.parse(JSON.stringify(rawConfig.analytics_engine_datasets)), [{ binding: "CALL_TOTALS", dataset: "receptor_relay_calls" }]);
  const local = experimental_readRawConfig({ config: new URL("../../wrangler.toml", import.meta.url).pathname }).rawConfig;
  assert.equal(local.analytics_engine_datasets, undefined);
});

test("the default Worker has separate storage and no production domains, services or credentials", () => {
  const local = experimental_readRawConfig({ config: new URL("../../wrangler.toml", import.meta.url).pathname }).rawConfig;
  assert.notEqual(local.name, rawConfig.name);
  assert.equal(local.compatibility_date, rawConfig.compatibility_date);
  assert.equal(local.workers_dev, true);
  for (const key of ["routes", "route", "r2_buckets", "ratelimits", "limits"] as const) assert.equal(local[key], undefined);
  assert.deepEqual(local.durable_objects, rawConfig.durable_objects);
  assert.deepEqual(local.migrations?.map(({ new_sqlite_classes }) => new_sqlite_classes), rawConfig.migrations?.map(({ new_sqlite_classes }) => new_sqlite_classes));
  assert.deepEqual({ ...local.vars }, { LIMITS_ENABLED: "false" });
  assert.equal(local.main, "src/index.ts");
  assert.equal(rawConfig.main, "src/hosted/index.ts");
});
test("the deployed APNs configuration uses app.receptor.ios with no secrets in vars", () => {
  assert.equal(vars.APNS_TOPIC, "app.receptor.ios");
  assert.deepEqual(Object.keys(vars).filter((name) => name.startsWith("APNS_")).sort(), ["APNS_TOPIC"]);
  assert.deepEqual(parseApnsConfig(vars), { kind: "unset" });
});

test("the deployed Apple sign-in values are the public ids only, and removal is off until both secrets are set", () => {
  const names = Object.keys(vars).filter((name) => name.startsWith("APPLE_")).sort();
  assert.deepEqual(names.map((name) => [name, vars[name]]), [
    ["APPLE_SIGN_IN_CLIENT_ID", "app.receptor.signin"], ["APPLE_SIGN_IN_KEY_ID", "426G4Y3HTT"], ["APPLE_SIGN_IN_TEAM_ID", "PKL8HLP63H"],
  ]);
  assert.deepEqual(parseAppleRevocationConfig(vars), { kind: "unset" });
});

for (const file of ["wrangler.toml", "wrangler.production.toml"]) {
  test(file + " builds the dashboard and lets only its hashed files past the Worker", () => {
    const { rawConfig } = experimental_readRawConfig({ config: new URL("../../" + file, import.meta.url).pathname });
    assert.deepEqual(JSON.parse(JSON.stringify([rawConfig.build, rawConfig.assets])), [
      { command: "npm run build" },
      { directory: basename(CLIENT_FOLDER), binding: "ASSETS", html_handling: "none", not_found_handling: "none", run_worker_first: ["/*", "!/assets/*"] },
    ]);
  });

  test(file + " notifies the relay when the caller disconnects", () => {
    const { rawConfig } = experimental_readRawConfig({ config: new URL("../../" + file, import.meta.url).pathname });
    assert.ok(rawConfig.compatibility_flags?.includes("enable_request_signal"));
  });
}
