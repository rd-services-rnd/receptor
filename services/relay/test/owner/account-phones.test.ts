import { test } from "node:test";
import assert from "node:assert/strict";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { buildWorld, namespace, ownerCookie, phoneId, postLink, requestLinkCode, worker } from "../support/gateway-world.ts";
import { ACCOUNT_PHONES_MAX, parsePhoneLinkChoice, parseStoredPhones } from "../../src/owner/account-phones.ts";

const OTHER = "ba9876543210";

function get(env: Record<string, unknown>, path: string, cookie: string): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`, { headers: { Cookie: cookie } }), env as never);
}

test("the phone choices read from requests and storage are checked", () => {
  assert.deepEqual(parsePhoneLinkChoice(null), { kind: "add" });
  assert.deepEqual(parsePhoneLinkChoice("new"), { kind: "add" });
  assert.deepEqual(parsePhoneLinkChoice(phoneId), { kind: "replace", phoneId });
  assert.equal(parsePhoneLinkChoice("ABC"), null);
  assert.deepEqual(parseStoredPhones([phoneId, phoneId, OTHER, 3]), [phoneId, OTHER]);
  assert.deepEqual(parseStoredPhones(undefined), []);
});

test("the link page offers to add the phone or replace one of the account's, and a replace releases that phone", async () => {
  const { env, owners } = await buildWorld();
  owners.get("user_owner1");
  const cookie = await ownerCookie();
  const empty = await (await get(env, "/link", cookie)).text();
  assert.match(empty, /<input type="hidden" name="link" value="new">/);
  assert.doesNotMatch(empty, /type="radio"/);
  (env.OWNER as { get: (n: string) => { addPhoneInPlaceOf(id: string, replacing: string | null): unknown } }).get("user_owner1").addPhoneInPlaceOf(OTHER, null);
  const page = await (await get(env, "/link", cookie)).text();
  assert.match(page, /<input[^>]*class="code-input"[^>]*name="code"[^>]*placeholder="XXXX-XXXX-XXXX"/);
  assert.match(page, /<input type="radio" name="link" value="new" required>/);
  assert.match(page, /Add a new phone/);
  assert.doesNotMatch(page, /<input[^>]*\bchecked\b/);
  assert.match(page, new RegExp(`<input type="radio" name="link" value="${OTHER}">`));
  assert.match(page, new RegExp(`Replace Phone ending ${OTHER.slice(-4)}`));
  const { code } = await (await requestLinkCode(env)).json() as { code: string };
  const linked = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/link`, {
    method: "POST", headers: { Cookie: cookie, Origin: GATEWAY_ORIGIN, "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ code, link: OTHER }).toString(),
  }), env as never);
  assert.equal(linked.status, 200);
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [phoneId]);
  const unchosen = ((await (await requestLinkCode(env)).json()) as { code: string }).code;
  const asked = await postLink(env, unchosen, cookie);
  assert.equal(asked.status, 400);
  assert.match(await asked.text(), /<h1>Choose how to link this phone<\/h1><p class="lead">Pick Add a new phone or one of the Replace choices, then enter the code again\.<\/p><div class="actions"><a class="btn primary" href="\/link">Link a phone<\/a><\/div>/);
  const kept = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/link`, {
    method: "POST", headers: { Cookie: cookie, Origin: GATEWAY_ORIGIN, "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ code: unchosen, link: "new" }).toString(),
  }), env as never);
  assert.equal(kept.status, 200, "the code wasn't used up by the request that had no choice");
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [phoneId]);
});

test("a full account links another phone only in place of one it has", async () => {
  const { env, owners, phoneRows } = await buildWorld();
  const cookie = await ownerCookie();
  env.PHONE = namespace((id) => new PhoneDO(id === phoneId ? phoneRows.ctx : fixture({ id, owner: id === OTHER ? "user_other" : "user_owner1" }).ctx, env));
  const owned = Array.from({ length: ACCOUNT_PHONES_MAX }, (_, index) => index.toString(16).padStart(12, "0"));
  const owner = (env.OWNER as { get: (name: string) => { addPhoneInPlaceOf(id: string, replacing: string | null): unknown } }).get("user_owner1");
  for (const id of owned) owner.addPhoneInPlaceOf(id, null);
  const { code } = await (await requestLinkCode(env)).json() as { code: string };
  for (const link of ["new", OTHER]) {
    assert.equal((await postLink(env, code, cookie, GATEWAY_ORIGIN, { link })).status, 409, link);
    assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), owned);
  }
  assert.equal((await postLink(env, code, cookie, GATEWAY_ORIGIN, { link: owned[0] })).status, 200);
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [...owned.slice(1), phoneId]);
});
