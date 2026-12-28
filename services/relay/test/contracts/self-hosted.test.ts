import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture } from "../support/durable-objects.ts";
import { buildWorld, ownerCookie, selfHosted, SelfHostedOwner } from "../support/gateway-world.ts";
import { ApiPath, type Overview } from "../../src/api/owner-api.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { routed, setUp } from "../support/file-link-world.ts";
import { FAIR_USE, FILE_LINK_REQUESTS_PER_DAY } from "../../src/usage/limits.ts";
import { toFileLinkDayKey } from "../../src/usage/meter.ts";

test("hosted settings cannot enable checkout, the site or billing in the independent Worker", async () => {
  const { env } = await buildWorld();
  Object.assign(env, { OWNER_AUTH: "clerk", SITE_ENABLED: "true", CHECKOUT_ENABLED: "true", PADDLE_WEBHOOK_SECRET: "test", BILLING_ACCOUNT_KEY: "test" });
  for (const path of ["/pricing", "/terms", "/privacy"]) {
    assert.equal((await selfHosted.fetch(new Request(GATEWAY_ORIGIN + path), env as never)).status, 404);
  }
  for (const path of ["/v1/updates/latest", "/v1/updates/apk/61", "/v1/billing/webhook/paddle"]) {
    const req = new Request("https://api.example.test" + path, { method: path.includes("billing") ? "POST" : "GET" });
    assert.equal((await selfHosted.fetch(req, env as never)).status, 404);
  }
  const headers = { Cookie: await ownerCookie() };
  const { hasPlans, usage } = await (await selfHosted.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Overview, { headers }), env as never)).json() as Overview;
  assert.deepEqual([hasPlans, usage.planName], [false, null]);
  assert.equal((await selfHosted.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Plans, { headers }), env as never)).status, 503);
  const page = await selfHosted.fetch(new Request(GATEWAY_ORIGIN, { headers }), env as never);
  assert.equal(page.status, 200);
  assert.doesNotMatch(await page.text(), /paddle|id="plan-section"|checkout-status|Usage and plan/i);
});

test("without an address limiter a signed link still reaches the phone and a bad tag does not", async () => {
  const { env, phone } = await setUp();
  delete env.FILE_LINK_LIMITER;
  const url = GATEWAY_ORIGIN + "/f/" + await routed() + "/photo";
  assert.equal((await selfHosted.fetch(new Request(url.replace("/f/", "/f/x")), env as never)).status, 404);
  assert.equal(phone.frames.length, 0);
  assert.equal(await (await selfHosted.fetch(new Request(url), env as never)).text(), "ok");
  assert.equal(phone.frames.length, 1);
});

test("disabling account limits admits both requests and file links beyond the daily and monthly budgets", () => {
  const now = Date.now();
  const owner = new SelfHostedOwner(fixture({ [toFileLinkDayKey(now)]: FILE_LINK_REQUESTS_PER_DAY }).ctx, { LIMITS_ENABLED: "false" } as never);
  owner.recordUsage({ requests: FAIR_USE.requestsPerDay, bytes: FAIR_USE.bytesPerMonth, durationMs: 0 }, now);
  assert.equal(owner.admitToolCall(now).state.kind, "within");
  assert.equal(owner.decideFileLinkAdmission(now).kind, "admitted");
});
