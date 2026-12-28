import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath, type Overview, PagePath } from "../../src/api/owner-api.ts";
import { type CheckoutEnv, parseCheckout, parsePortalUrl } from "../../src/hosted/checkout.ts";
import { type OwnerDO } from "../support/durable-objects.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { buildWorld, ownerCookie, worker } from "../support/gateway-world.ts";
import { MADE_UP_ACCOUNT_KEY as ACCOUNT_KEY, PAID_LIMITS, PRICE_IDS as PRICES, SANDBOX_CHECKOUT } from "../support/paddle-vector.ts";

const PRICE_IDS = {
  plus: { monthly: PRICES.PADDLE_PLUS_MONTHLY_PRICE_ID, yearly: PRICES.PADDLE_PLUS_YEARLY_PRICE_ID },
  pro: { monthly: PRICES.PADDLE_PRO_MONTHLY_PRICE_ID, yearly: PRICES.PADDLE_PRO_YEARLY_PRICE_ID },
};
const PORTAL = "https://sandbox-customer-portal.paddle.com/cpl_01hv0000000000000000000000";

const GATEWAY: CheckoutEnv = { ZONE: "example.test", GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: "route-key" };

test("checkout opens only when it is switched on and every sandbox value is in place", () => {
  assert.deepEqual(parseCheckout({ ...GATEWAY, ...SANDBOX_CHECKOUT }), {
    kind: "open", paddle: { environment: "sandbox", clientToken: SANDBOX_CHECKOUT.PADDLE_CLIENT_TOKEN, priceIds: PRICE_IDS }, accountKey: ACCOUNT_KEY,
  });
  const missing: Partial<CheckoutEnv>[] = [
    { CHECKOUT_ENABLED: "false" }, { CHECKOUT_ENABLED: undefined }, { CHECKOUT_ENABLED: "TRUE" },
    { PADDLE_ENVIRONMENT: "production" }, { PADDLE_ENVIRONMENT: undefined },
    { PADDLE_CLIENT_TOKEN: "live_0123456789abcdef0123456789a" }, { PADDLE_CLIENT_TOKEN: undefined }, { PADDLE_CLIENT_TOKEN: "test_x" },
    { BILLING_ACCOUNT_KEY: undefined }, { PLUS_REQUESTS_PER_DAY: undefined }, { PRO_BYTES_PER_MONTH: "5" },
    { GATEWAY_HOST: undefined }, { GATEWAY_ROUTE_KEY: undefined },
  ];
  for (const change of missing) assert.deepEqual(parseCheckout({ ...GATEWAY, ...SANDBOX_CHECKOUT, ...change }), { kind: "coming-soon" }, JSON.stringify(change));
});

test("the portal link is used only when it is the sandbox portal over https", () => {
  assert.equal(parsePortalUrl({ ...GATEWAY, PADDLE_ENVIRONMENT: "sandbox", PADDLE_PORTAL_URL: PORTAL }), PORTAL);
  for (const url of [undefined, "", "http://sandbox-customer-portal.paddle.com/cpl_1", "https://customer-portal.paddle.com/cpl_1", "https://evil.example/cpl_1", "not a url"]) {
    assert.equal(parsePortalUrl({ ...GATEWAY, PADDLE_ENVIRONMENT: "sandbox", PADDLE_PORTAL_URL: url }), null, String(url));
  }
  assert.equal(parsePortalUrl({ ...GATEWAY, PADDLE_PORTAL_URL: PORTAL }), null);
});

async function readPage(extra: Record<string, unknown>, path: string): Promise<Response> {
  const { env } = await buildWorld();
  Object.assign(env, extra);
  return worker.fetch(new Request(GATEWAY_ORIGIN + path, { headers: { Cookie: await ownerCookie() } }), env as never);
}

async function readPolicy(extra: Record<string, unknown>, path: string): Promise<Record<string, string>> {
  const policy = (await readPage(extra, path)).headers.get("content-security-policy")!;
  return Object.fromEntries(policy.split("; ").map((directive) => [directive.split(" ")[0], directive]));
}

test("with checkout off no page may load anything from Paddle", async () => {
  for (const extra of [PAID_LIMITS, { ...SANDBOX_CHECKOUT, CHECKOUT_ENABLED: "false", PADDLE_PORTAL_URL: PORTAL }]) {
    for (const path of ["/", PagePath.Plan]) {
      const page = await readPage(extra, path);
      assert.equal(page.status, 200);
      assert.doesNotMatch(page.headers.get("content-security-policy")!, /paddle/, path);
      assert.doesNotMatch(await page.text(), /paddle|test_0123|pri_01|receptor_account_tag/, path);
    }
  }
});

test("with checkout on only the plan page may load Paddle, from exactly the sandbox checkout hosts", async () => {
  const plan = await readPolicy(SANDBOX_CHECKOUT, PagePath.Plan);
  assert.equal(plan["script-src"], "script-src 'self' https://cdn.paddle.com");
  assert.equal(plan["frame-src"], "frame-src https://sandbox-buy.paddle.com");
  assert.equal(plan["connect-src"], "connect-src 'self' https://sandbox-checkout-service.paddle.com");
  for (const path of ["/", PagePath.Settings, PagePath.Agents]) {
    const other = await readPolicy(SANDBOX_CHECKOUT, path);
    assert.deepEqual([other["script-src"], other["connect-src"], other["frame-src"]], ["script-src 'self'", "connect-src 'self'", undefined], path);
  }
});

test("a paid account's overview names its plan and that plan's limits from config", async () => {
  for (const [tier, name, limits] of [
    ["plus", "Plus", { callsPerDay: 3_000, bytesPerMonth: 5_000_000_000 }],
    ["pro", "Pro", { callsPerDay: 20_000, bytesPerMonth: 25_000_000_000 }],
  ] as const) {
    const { env } = await buildWorld();
    Object.assign(env, PAID_LIMITS);
    const owner = (env.OWNER as { get: (n: string) => InstanceType<typeof OwnerDO> }).get("user_owner1");
    owner.applyTierChange({ subscriptionId: "sub_1", tier: tier as never, eventId: "evt_1", changedAtMs: 1 });
    const { usage } = await (await worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Overview, { headers: { Cookie: await ownerCookie() } }), env as never)).json() as Overview;
    assert.deepEqual([usage.planName, usage.limits], [name, limits]);
  }
});

test("checkout needs four distinct price ids, and any missing, repeated or malformed one keeps it closed", () => {
  for (const name of Object.keys(PRICES) as (keyof typeof PRICES)[]) {
    for (const value of [undefined, "", "bad", "pro_01hv0000000000000000000000", PRICES[name].toUpperCase()]) {
      assert.equal(parseCheckout({ ...GATEWAY, ...SANDBOX_CHECKOUT, [name]: value }).kind, "coming-soon", `${name} ${String(value)}`);
    }
    const repeated = Object.values(PRICES).find((id) => id !== PRICES[name])!;
    assert.equal(parseCheckout({ ...GATEWAY, ...SANDBOX_CHECKOUT, [name]: repeated }).kind, "coming-soon", `${name} repeated`);
  }
});

test("live checkout uses only the live hosts", async () => {
  const live = { ...SANDBOX_CHECKOUT, PADDLE_ENVIRONMENT: "production", PADDLE_CLIENT_TOKEN: SANDBOX_CHECKOUT.PADDLE_CLIENT_TOKEN.replace("test_", "live_") };
  const plan = await readPolicy(live, PagePath.Plan);
  assert.equal(plan["frame-src"], "frame-src https://buy.paddle.com");
  assert.equal(plan["connect-src"], "connect-src 'self' https://checkout-service.paddle.com");
  const portal = PORTAL.replace("sandbox-", "");
  assert.equal(parsePortalUrl({ ...GATEWAY, ...live, PADDLE_PORTAL_URL: portal }), portal);
  assert.equal(parsePortalUrl({ ...GATEWAY, ...live, PADDLE_PORTAL_URL: PORTAL }), null);
});
