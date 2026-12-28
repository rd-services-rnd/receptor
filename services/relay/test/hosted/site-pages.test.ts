import { test } from "node:test";
import assert from "node:assert/strict";
import { buildAccountTag } from "../../src/hosted/billing-account.ts";
import { fixture, OwnerDO } from "../support/durable-objects.ts";
import { ISSUER, JWKS_URL } from "../support/owner-jwt.ts";
import { namespace, ownerCookie, routeKey, untouchable, worker } from "../support/gateway-world.ts";
import { openPage, reply } from "../support/fake-browser.ts";
import { buildFakePaddle } from "../support/paddle-fake.ts";
import { MADE_UP_ACCOUNT_KEY as ACCOUNT_KEY, PAID_LIMITS, SANDBOX_CHECKOUT } from "../support/paddle-vector.ts";

const SITE = "https://receptor.sh";
const SOURCE = "https://github.com/example-org/example";
const GATEWAY_ON = { GATEWAY_ROUTE_KEY: routeKey };
const STATIC_POLICY = /^default-src 'none'; style-src 'nonce-[0-9a-f]{32}'; form-action 'none'; frame-ancestors 'none'; base-uri 'none'$/;
const AMERICAN = /\b\w+iz(e|ed|es|ing|ation)\b|\bcolou?r\b(?<!colour)|\bcanceled\b|\bcenter\b|\blicense\b|\bbehavior\b/i;

function buildEnv(extra: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    ZONE: "receptorrelay.com", CONTROL_LABEL: "api", GATEWAY_HOST: "mcp.receptor.sh",
    CLERK_ISSUER: ISSUER, CLERK_JWKS_URL: JWKS_URL, CLERK_PUBLISHABLE_KEY: "pk_test_synthetic",
    SITE_ENABLED: "true", DASHBOARD_HOST: "receptor.sh", SOURCE_REPOSITORY_URL: SOURCE, ...PAID_LIMITS,
    PHONE: untouchable("PHONE"), OWNER: untouchable("OWNER"), LINK_CODES: untouchable("LINK_CODES"),
    ...extra,
  };
}

async function get(env: Record<string, unknown>, url: string, init: RequestInit = {}): Promise<Response> {
  return worker.fetch(new Request(url, init), env as never);
}

function toVisibleText(html: string): string {
  return html.replace(/<style[\s\S]*?<\/style>/g, "").replace(/<[^>]+>/g, " ");
}

test("with the site on, pricing answers on the dashboard host only, before the gateway has a route key", async () => {
  const env = buildEnv();
  const path = "/pricing";
  const res = await get(env, `${SITE}${path}`);
  assert.equal(res.status, 200, path);
  assert.equal(res.headers.get("content-type"), "text/html; charset=utf-8");
  assert.equal((await get(env, `https://mcp.receptorrelay.com${path}`)).status, 404, path);
  assert.equal((await get(env, `https://api.receptorrelay.com${path}`)).status, 404, path);
  assert.equal((await get(env, `${SITE}${path}`, { method: "POST", body: "{}" })).status, 404, path);
  for (const path of ["/", "/pricing/", "/terms.html", "/activity"]) assert.equal((await get(env, `${SITE}${path}`)).status, 404, path);
});

test("with the site flag off or unset, the pages are absent on the dashboard host", async () => {
  for (const flag of ["false", undefined, "TRUE", "1"]) {
    const res = await get(buildEnv({ SITE_ENABLED: flag }), `${SITE}/pricing`);
    assert.equal(res.status, 404, String(flag));
    assert.equal(await res.text(), "Not found");
  }
});

test("only the hosted dashboard redirects legal pages, without forwarding query strings", async () => {
  for (const path of ["/terms", "/privacy"]) {
    for (const method of ["GET", "HEAD"]) {
      for (const enabled of ["true", "false"]) {
        const env = buildEnv({ SITE_ENABLED: enabled, DASHBOARD_HOST: "mcp.receptor.sh" });
        const res = await get(env, `https://mcp.receptor.sh${path}?private=value`, { method });
        assert.equal(res.status, 302);
        assert.equal(res.headers.get("location"), SITE + path);
      }
      for (const host of ["receptor.sh", "example.org"]) {
        const res = await get(buildEnv({ DASHBOARD_HOST: host }), `https://${host}${path}`, { method });
        assert.equal(res.status, 404);
        assert.equal(res.headers.get("location"), null);
      }
    }
  }
});

test("the source link appears only for a GitHub repository address", async () => {
  for (const url of [undefined, "", "http://github.com/example-org/example", "https://evil.example/example-org/example", "https://github.com/example-org/example\"><script>"]) {
    const html = await (await get(buildEnv({ SOURCE_REPOSITORY_URL: url }), `${SITE}/pricing`)).text();
    assert.doesNotMatch(html, /Source code/, String(url));
  }
});

test("with checkout off, pricing shows both plans with limits from config, a disabled Coming soon button, and no Paddle at all", async () => {
  for (const extra of [{}, { ...SANDBOX_CHECKOUT, CHECKOUT_ENABLED: "false" }, { ...SANDBOX_CHECKOUT, ...GATEWAY_ON, CHECKOUT_ENABLED: "false" }]) {
    const res = await get(buildEnv(extra), `${SITE}/pricing`, { headers: { Cookie: await ownerCookie("user_owner1", { origin: SITE }) } });
    const html = await res.text();
    const text = toVisibleText(html);
    assert.match(res.headers.get("content-security-policy")!, STATIC_POLICY);
    assert.match(text, /Free, under fair use: 500 calls a day and 1 GB of data a month for each account\./);
    assert.match(text, / Plus  3,000 calls a day and 5 GB of data a month\.  US\$3\.99 a month or US\$39\.99 a year\. /);
    assert.match(text, / Pro  20,000 calls a day and 25 GB of data a month\.  US\$12\.99 a month or US\$129\.99 a year\. /);
    assert.match(text, /Prices include tax\./);
    assert.match(html, /<button id="buy" type="button" disabled>Coming soon<\/button>/);
    assert.doesNotMatch(text, /A\$/);
    assert.doesNotMatch(html, /<script|paddle\.com|test_0123|pri_01/);
    assert.doesNotMatch(text, AMERICAN);
  }
});

function findBlockEnd(style: string, start: number): number {
  let depth = 0;
  for (let index = start; index < style.length; index += 1) {
    if (style[index] === "{") depth += 1;
    if (style[index] === "}" && --depth === 0) return index + 1;
  }
  throw new Error("Unclosed block");
}

test("the line above Plan takes the page's light divider, and the dark one in dark mode, since no rule after the dark block sets it", async () => {
  const html = await (await get(buildEnv(), `${SITE}/pricing`)).text();
  const style = html.match(/<style[^>]*>([\s\S]*?)<\/style>/)![1];
  const darkStart = style.indexOf("@media(prefers-color-scheme:dark)");
  const darkEnd = findBlockEnd(style, darkStart);
  assert.match(style.slice(0, darkStart), /\.plan\{border-top:1px solid #ddd\}/);
  assert.match(style.slice(darkStart, darkEnd), /\.plan\{border-color:#333\}/);
  assert.doesNotMatch(style.slice(darkEnd), /border/);
  assert.match(html, /<section id="plan-section" class="plan"><h2>Paid plans<\/h2>/);
});

test("pricing leaves out a plan's limits until they are set, and still shows its prices", async () => {
  const text = toVisibleText(await (await get(buildEnv({ PLUS_REQUESTS_PER_DAY: undefined }), `${SITE}/pricing`)).text());
  assert.match(text, / Plus  US\$3\.99 a month or US\$39\.99 a year\. /);
  assert.match(text, / Pro  20,000 calls a day and 25 GB of data a month\. /);
});

test("with checkout open, pricing asks a signed-out visitor to sign in and still loads no script", async () => {
  const res = await get(buildEnv({ ...SANDBOX_CHECKOUT, ...GATEWAY_ON }), `${SITE}/pricing`);
  const html = await res.text();
  assert.match(html, /<a id="buy-sign-in" href="\/">Sign in to choose a plan<\/a>/);
  assert.doesNotMatch(html, /<button/);
  assert.doesNotMatch(html, /<script/);
  assert.match(res.headers.get("content-security-policy")!, STATIC_POLICY);
});

test("with checkout open, a signed-in free owner gets Paddle's sandbox checkout with their own tagged account", async () => {
  const owners = new Map<string, ReturnType<typeof fixture>>();
  const env = buildEnv({ ...SANDBOX_CHECKOUT, ...GATEWAY_ON });
  env.OWNER = namespace((name) => { const f = fixture({}); owners.set(name, f); return new OwnerDO(f.ctx, env); });
  const res = await get(env, `${SITE}/pricing`, { headers: { Cookie: await ownerCookie("user_buyer9", { origin: SITE }) } });
  const policy = res.headers.get("content-security-policy")!;
  assert.match(policy, /script-src 'nonce-[0-9a-f]{32}' https:\/\/cdn\.paddle\.com; frame-src https:\/\/sandbox-buy\.paddle\.com; connect-src https:\/\/sandbox-checkout-service\.paddle\.com/);
  const html = await res.text();
  assert.deepEqual([...owners.keys()], ["user_buyer9"]);
  assert.equal(owners.get("user_buyer9")!.rows.size, 0);
  const paddle = buildFakePaddle();
  const browser = openPage(html, null, () => reply(404, "none"), { Paddle: paddle });
  assert.equal(browser.elements.get("plan")!.textContent, "Your plan: Free");
  await browser.elements.get("buy-pro-yearly")!.click();
  const opened = JSON.parse(JSON.stringify(paddle.opened)) as { customData: unknown }[];
  assert.deepEqual(opened[0].customData, { receptor_account: "user_buyer9", receptor_account_tag: await buildAccountTag("user_buyer9", ACCOUNT_KEY) });
});

test("a session made for another site doesn't count as signed in on the pricing page", async () => {
  const res = await get(buildEnv({ ...SANDBOX_CHECKOUT, ...GATEWAY_ON }), `${SITE}/pricing`, { headers: { Cookie: await ownerCookie("user_buyer9") } });
  assert.match(await res.text(), /id="buy-sign-in"/);
});
