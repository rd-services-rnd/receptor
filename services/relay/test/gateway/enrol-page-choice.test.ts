import { test } from "node:test";
import assert from "node:assert/strict";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { worker } from "../support/gateway-world.ts";
import { buildEnrolWorld, buildVerifier, enrol, enrolCookie, enrolPhone, readGrant } from "../support/enrol-world.ts";
import { ACCOUNT_PHONES_MAX } from "../../src/owner/account-phones.ts";

type Env = Record<string, unknown>;

const JOINS = "&joinsAgents=true";

async function openPage(env: Env, query: string, cookie?: string): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}/enrol?challenge=${query}`, { headers: cookie ? { Cookie: cookie } : {} }), env as never);
}

async function readPage(env: Env, query: string): Promise<string> {
  const page = await openPage(env, query, await enrolCookie());
  assert.equal(page.status, 200);
  return page.text();
}

async function press(env: Env, query: string, link: string): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}/enrol?challenge=${query}`, {
    method: "POST", headers: { Cookie: await enrolCookie(), Origin: GATEWAY_ORIGIN }, body: new URLSearchParams({ link }),
  }), env as never);
}

async function fillAccount(env: Env): Promise<string[]> {
  const ids: string[] = [];
  while (ids.length < ACCOUNT_PHONES_MAX) ids.push(await enrolPhone(env));
  return ids;
}

test("an app that asks add or replace itself gets a page that only links the phone, and linking keeps the others", async () => {
  const { env, owners } = buildEnrolWorld();
  const first = await enrolPhone(env);
  const { challenge, verifier } = buildVerifier();
  const html = await readPage(env, challenge + JOINS);
  assert.match(html, /<h1>Link this phone<\/h1><p class="lead">It will be linked to owner@example\.com\.<\/p>/);
  assert.match(html, /<input type="hidden" name="link" value="new">.*Link<\/button>/);
  assert.doesNotMatch(html, /Replace|type="radio"/);
  assert.ok(html.includes(`action="/enrol?challenge=${challenge}&amp;joinsAgents=true"`));
  const grant = await readGrant(await press(env, challenge + JOINS, "new"));
  const { id } = await (await enrol(env, { kind: "gateway", grant, verifier, joinsAgents: true })).json() as { id: string };
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [first, id]);
});

test("when the account is full, that page asks only which phone to replace and says it affects every app", async () => {
  const { env, owners } = buildEnrolWorld();
  const ids = await fillAccount(env);
  const { challenge, verifier } = buildVerifier();
  const html = await readPage(env, challenge + JOINS);
  assert.match(html, /<h1>Replace a phone<\/h1><p class="lead">It will be linked to owner@example\.com\.<\/p>/);
  assert.match(html, /Your account already has 10 phones\. Choose one to replace\./);
  assert.match(html, /Use a different account<\/button>/);
  assert.match(html, /All connected apps stop using the phone you replace\. You can then add this phone to each app in Receptor\./);
  assert.match(html, /Replace for all connected apps<\/button>/);
  assert.equal(html.match(/type="radio"/g)?.length, ids.length);
  assert.doesNotMatch(html, /value="new"|<input[^>]*\bchecked\b/);
  const grant = await readGrant(await press(env, challenge + JOINS, ids[3]));
  const { id } = await (await enrol(env, { kind: "gateway", grant, verifier, joinsAgents: true })).json() as { id: string };
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [...ids.filter((other) => other !== ids[3]), id]);
});

test("if the account fills up after the page opened, its way back leads to the choice of phone", async () => {
  const { env } = buildEnrolWorld();
  await fillAccount(env);
  const { challenge } = buildVerifier();
  const full = await press(env, challenge + JOINS, "new");
  assert.equal(full.status, 409);
  const back = /<a class="btn primary" href="([^"]+)">Back to linking/.exec(await full.text())![1].replaceAll("&amp;", "&");
  assert.equal(back, `/enrol?challenge=${challenge}${JOINS}`);
  assert.match(await readPage(env, challenge + JOINS), /<h1>Replace a phone<\/h1>/);
});

for (const query of ["", "&joinsAgents=false", "&joinsAgents=", "&joinsAgents=1"]) {
  test(`an older app's page still offers every choice (${query || "no parameter"})`, async () => {
    const { env } = buildEnrolWorld();
    const first = await enrolPhone(env);
    const html = await readPage(env, buildVerifier().challenge + query);
    assert.match(html, /<h1>Link this phone<\/h1>/);
    assert.match(html, /<input type="radio" name="link" value="new" required>/);
    assert.ok(html.includes(`<input type="radio" name="link" value="${first}">`));
  });
}

test("signing in first keeps the parameter", async () => {
  const { env } = buildEnrolWorld();
  const { challenge } = buildVerifier();
  const next = `/enrol?challenge=${challenge}${JOINS}`;
  const res = await openPage(env, challenge + JOINS);
  const to = new URL(res.headers.get("location")!, GATEWAY_ORIGIN);
  assert.equal(to.searchParams.get("next"), next);
  assert.equal((await worker.fetch(new Request(to), env as never)).status, 200);
});
