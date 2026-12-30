import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture } from "../support/durable-objects.ts";
import { GATEWAY_ORIGIN, serveJwks, signOwnerToken } from "../support/owner-jwt.ts";
import { worker } from "../support/gateway-world.ts";
import { ENROL_GRANT_TTL_MS } from "../../src/owner/enrol-grant.ts";
import { isLowS, isSignedBy } from "../support/narrow-keys.ts";
import { ACCOUNT_TEST_VECTOR } from "../support/account-vector.ts";
import { keys, OWNER_EMAIL, buildEnrolWorld, enrolCookie, buildVerifier, askForGrant, readLink, readGrant, enrol, enrolPhone } from "../support/enrol-world.ts";

const REFUSED_PAGE_TITLE = "Can't add this phone yet";

async function signInWithClerk(env: Record<string, unknown>, challenge: string, claims: Record<string, unknown>): Promise<string> {
  const next = `/enrol?challenge=${challenge}`;
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/signin`, {
    method: "POST", headers: { Origin: GATEWAY_ORIGIN }, body: new URLSearchParams({ token: await signOwnerToken("user_owner1", { claims }), next }),
  }), env as never);
  assert.deepEqual([res.status, res.headers.get("location")], [303, next]);
  return res.headers.getSetCookie()[0].split(";")[0];
}

function openEnrolPage(env: Record<string, unknown>, challenge: string, cookie?: string): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}/enrol?challenge=${challenge}`, { headers: cookie ? { Cookie: cookie } : {} }), env as never);
}

function hasStoredGrant(owners: Map<string, ReturnType<typeof fixture>>): boolean {
  return [...owners.values()].some((f) => f.rows.has("enrol-grant"));
}

test("a signed-in owner's grant enrols a gateway phone linked to that account", async () => {
  const { env, owners, phones } = buildEnrolWorld();
  const { verifier, challenge } = buildVerifier();
  const page = await askForGrant(env, challenge, await enrolCookie());
  assert.equal(page.status, 200);
  assert.equal(page.headers.get("cache-control"), "no-store");
  const grant = await readGrant(page);
  assert.match(grant, /^user_owner1\.[0-9a-f]{64}$/);

  const res = await enrol(env, { kind: "gateway", grant, verifier });
  assert.equal(res.status, 200);
  const reply = await res.json() as { id: string; secret: string; host: string; url: string; socket: string };
  assert.match(reply.id, /^[0-9a-f]{12}$/);
  assert.match(reply.secret, /^[0-9a-f]{64}$/);
  assert.equal(reply.host, `${reply.id}.example.test`);
  assert.equal(reply.url, `${GATEWAY_ORIGIN}/mcp`);
  assert.equal(reply.socket, "wss://api.example.test/v1/phone");
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [reply.id]);
  assert.equal(phones.get(reply.id)!.rows.get("owner"), "user_owner1");
  assert.equal(owners.get("user_owner1")!.rows.has("enrol-grant"), false);
});

test("opening the enrol page never makes a grant, even with a link choice in its address", async () => {
  const { env, owners } = buildEnrolWorld();
  const { challenge } = buildVerifier();
  for (const query of [challenge, `${challenge}&link=new`]) {
    const page = await openEnrolPage(env, query, await enrolCookie());
    assert.equal(page.status, 200);
    assert.doesNotMatch(await page.text(), /enrolGrant|app\.receptor\.broker/);
  }
  assert.equal(hasStoredGrant(owners), false);
});

test("a press on the enrol page with no choice is refused and makes no grant", async () => {
  const { env, owners } = buildEnrolWorld();
  const { challenge } = buildVerifier();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/enrol?challenge=${challenge}`, {
    method: "POST", headers: { Cookie: await enrolCookie(), Origin: GATEWAY_ORIGIN }, body: new URLSearchParams(),
  }), env as never);
  assert.equal(res.status, 400);
  assert.equal(hasStoredGrant(owners), false);
});

test("a grant works once, only with its own verifier, and only before it expires", async () => {
  const { env, owners } = buildEnrolWorld();
  const { verifier, challenge } = buildVerifier();
  const grant = await readGrant(await askForGrant(env, challenge, await enrolCookie()));
  const wrong = await enrol(env, { kind: "gateway", grant, verifier: buildVerifier().verifier });
  assert.equal(wrong.status, 403);
  assert.deepEqual(await wrong.json(), { error: "sign_in_again" });
  assert.equal((await enrol(env, { kind: "gateway", grant, verifier })).status, 200);
  const again = await enrol(env, { kind: "gateway", grant, verifier });
  assert.equal(again.status, 403);
  assert.deepEqual(await again.json(), { error: "sign_in_again" });

  const late = buildVerifier();
  const lateGrant = await readGrant(await askForGrant(env, late.challenge, await enrolCookie()));
  const stored = owners.get("user_owner1")!.rows.get("enrol-grant") as { expiresAtMs: number };
  owners.get("user_owner1")!.rows.set("enrol-grant", { ...stored, expiresAtMs: stored.expiresAtMs - ENROL_GRANT_TTL_MS });
  assert.equal((await enrol(env, { kind: "gateway", grant: lateGrant, verifier: late.verifier })).status, 403);
  assert.equal(owners.get("user_owner1")!.rows.has("enrol-grant"), false);
});

test("a grant for one account can't enrol a phone on another", async () => {
  const { env, owners } = buildEnrolWorld();
  const { verifier, challenge } = buildVerifier();
  const grant = await readGrant(await askForGrant(env, challenge, await enrolCookie()));
  const forged = grant.replace(/^user_owner1\./, "user_owner2.");
  assert.equal((await enrol(env, { kind: "gateway", grant: forged, verifier })).status, 403);
  assert.equal(owners.get("user_owner2")?.rows.has("phones") ?? false, false);
});

test("an enrolment with no grant is refused and creates nothing", async () => {
  const { env, phones } = buildEnrolWorld();
  for (const body of [{ code: "c" }, { kind: "other" }, {}]) {
    const res = await enrol(env, body);
    assert.equal(res.status, 400, JSON.stringify(body));
    assert.deepEqual(await res.json(), { error: "bad_enrolment" }, JSON.stringify(body));
  }
  const withoutGrant = await enrol(env, { kind: "gateway" });
  assert.equal(withoutGrant.status, 403);
  assert.deepEqual(await withoutGrant.json(), { error: "sign_in_again" });
  assert.equal(phones.size, 0);
});

test("the enrol page sends an owner with no session to sign in first and keeps the challenge", async () => {
  const { env, owners } = buildEnrolWorld();
  const { challenge } = buildVerifier();
  const res = await openEnrolPage(env, challenge);
  assert.equal(res.status, 302);
  const to = new URL(res.headers.get("location")!, GATEWAY_ORIGIN);
  assert.equal(to.pathname, "/signin");
  assert.equal(to.searchParams.get("next"), `/enrol?challenge=${challenge}`);
  assert.equal(owners.size, 0);
  const signIn = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${to.pathname}${to.search}`), env as never);
  assert.equal(signIn.status, 200);
});

test("the enrol page refuses a missing or malformed challenge and stores nothing", async () => {
  const { env, owners } = buildEnrolWorld();
  for (const challenge of ["", "short", `${"a".repeat(42)}+`, "a".repeat(44)]) {
    for (const ask of [openEnrolPage, askForGrant]) assert.equal((await ask(env, encodeURIComponent(challenge), await enrolCookie())).status, 400, challenge);
  }
  assert.equal(hasStoredGrant(owners), false);
});

test("with the gateway not configured, neither the enrol page nor gateway enrolment exists", async () => {
  const { env, phones } = buildEnrolWorld();
  env.GATEWAY_ROUTE_KEY = undefined;
  const { verifier, challenge } = buildVerifier();
  assert.equal((await openEnrolPage(env, challenge, await enrolCookie())).status, 404);
  assert.equal((await enrol(env, { kind: "gateway", grant: `user_owner1.${"c".repeat(64)}`, verifier })).status, 404);
  assert.equal(phones.size, 0);
});

test("the enrol link carries the account's email and a relay signature over the challenge, the grant and that email", async () => {
  const { env } = buildEnrolWorld();
  const { challenge } = buildVerifier();
  const link = await readLink(await askForGrant(env, challenge, await enrolCookie()));
  assert.match(link, /^app\.receptor\.broker:\/\/enrol\?enrolGrant=user_owner1\.[0-9a-f]{64}&account=owner%40example\.com&signature=[A-Za-z0-9_-]{86}$/);
  const params = new URL(link).searchParams;
  assert.deepEqual([...params.keys()], ["enrolGrant", "account", "signature"]);
  assert.equal(params.get("account"), OWNER_EMAIL);
  const statement = new TextEncoder().encode(["receptor-relay-v1", "enrol", challenge, params.get("enrolGrant"), OWNER_EMAIL].join("\n"));
  assert.equal(await isSignedBy(keys.publicKey, params.get("signature")!, statement), true);
  assert.equal(isLowS(params.get("signature")!), true);
});

test("the enrol link encodes an email with a plus sign and signs the email as written", async () => {
  const { env } = buildEnrolWorld();
  const { challenge } = buildVerifier();
  const email = "owner+receptor@example.com";
  const link = await readLink(await askForGrant(env, challenge, await enrolCookie(email)));
  assert.match(link, /&account=owner%2Breceptor%40example\.com&/);
  const params = new URL(link).searchParams;
  assert.equal(params.get("account"), email);
  const statement = new TextEncoder().encode(["receptor-relay-v1", "enrol", challenge, params.get("enrolGrant"), email].join("\n"));
  assert.equal(await isSignedBy(keys.publicKey, params.get("signature")!, statement), true);
});

test("a session with no usable ASCII email gets a refusal page and no grant is stored", async () => {
  const restore = serveJwks();
  const warnings: unknown[][] = [];
  const warn = console.warn;
  console.warn = (...args: unknown[]) => { warnings.push(args); };
  try {
    const { env, owners } = buildEnrolWorld();
    const { challenge } = buildVerifier();
    const emails: unknown[] = [undefined, null, 7, ...ACCOUNT_TEST_VECTOR.refused];
    for (const email of emails) {
      const res = await askForGrant(env, challenge, await signInWithClerk(env, challenge, { email }));
      assert.equal(res.status, 503, JSON.stringify(email));
      assert.equal(res.headers.get("cache-control"), "no-store");
      const html = await res.text();
      assert.match(html, new RegExp(REFUSED_PAGE_TITLE));
      assert.equal(html.includes("app.receptor.broker://"), false);
    }
    assert.deepEqual([...owners.values()].flatMap(owner => [...owner.rows.keys()]), []);
    assert.deepEqual(warnings, emails.map(() => ["Enrol refused: session has no account email"]));
  } finally { console.warn = warn; restore(); }
});

test("with no usable relay signing key the enrol page refuses and no grant is stored", async () => {
  const warnings: unknown[][] = [];
  const warn = console.warn;
  console.warn = (...args: unknown[]) => { warnings.push(args); };
  try {
    const { env, owners } = buildEnrolWorld();
    const { challenge } = buildVerifier();
    for (const key of [undefined, "", "not a key", keys.privateKeyText.slice(0, -4)]) {
      if (key === undefined) delete env.RELAY_NARROW_KEY; else env.RELAY_NARROW_KEY = key;
      const res = await askForGrant(env, challenge, await enrolCookie());
      assert.equal(res.status, 503, String(key));
      assert.match(await res.text(), new RegExp(REFUSED_PAGE_TITLE));
    }
    assert.deepEqual([...owners.values()].flatMap(owner => [...owner.rows.keys()]), []);
    assert.deepEqual(warnings.filter(([line]) => String(line).startsWith("Enrol refused")), Array(4).fill(["Enrol refused: no relay signing key"]));
  } finally { console.warn = warn; }
});

test("a malformed challenge is refused with 400 before the email or the signing key is checked", async () => {
  const { env, owners } = buildEnrolWorld();
  delete env.RELAY_NARROW_KEY;
  const res = await askForGrant(env, "short", await enrolCookie(null));
  assert.equal(res.status, 400);
  assert.deepEqual([...owners.values()].flatMap(owner => [...owner.rows.keys()]), []);
});

test("an account with a phone is asked whether the next is new or replaces one, before any grant is made", async () => {
  const { env, owners } = buildEnrolWorld();
  const first = await enrolPhone(env);
  const { challenge } = buildVerifier();
  const page = await openEnrolPage(env, challenge, await enrolCookie());
  assert.equal(page.status, 200);
  const html = await page.text();
  assert.match(html, /<h1>Link this phone<\/h1><p class="lead">It will be linked to owner@example\.com\.<\/p>/);
  assert.ok(html.includes(`<form method="post" action="/enrol?challenge=${challenge}">`));
  assert.match(html, /<input type="radio" name="link" value="new" required>/);
  assert.match(html, new RegExp(`<input type="radio" name="link" value="${first}">.*Replace Phone ending ${first.slice(-4)}`));
  assert.doesNotMatch(html, /<input[^>]*\bchecked\b/);
  assert.doesNotMatch(html, /enrolGrant/);
  assert.equal(owners.get("user_owner1")!.rows.has("enrol-grant"), false);
  assert.equal((await askForGrant(env, challenge, await enrolCookie(), "NOT-AN-ID")).status, 400);
});

test("a phone enrolled as new joins the account beside the first, and both keep taking the account's requests", async () => {
  const { env, owners, phones } = buildEnrolWorld();
  const first = await enrolPhone(env);
  const second = await enrolPhone(env, "new");
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [first, second]);
  assert.equal(phones.get(first)!.rows.get("owner"), "user_owner1");
  assert.equal(phones.get(second)!.rows.get("owner"), "user_owner1");
});

test("a phone enrolled to replace another releases it, which no longer takes the account's requests", async () => {
  const { env, owners, phones } = buildEnrolWorld();
  const first = await enrolPhone(env);
  const kept = await enrolPhone(env, "new");
  const third = await enrolPhone(env, first);
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones"), [kept, third]);
  assert.equal(phones.get(first)!.rows.has("owner"), false);
  assert.equal(phones.get(third)!.rows.get("owner"), "user_owner1");
});

test("an account with ten phones is told so, and can only replace one", async () => {
  const { env, owners } = buildEnrolWorld();
  const ids = [await enrolPhone(env)];
  for (let i = 1; i < 10; i++) ids.push(await enrolPhone(env, "new"));
  const full = await askForGrant(env, buildVerifier().challenge, await enrolCookie());
  assert.equal(full.status, 409);
  const fullPage = await full.text();
  assert.match(fullPage, /You can link up to 10 phones\. .*Remove this phone.*Remove this iPhone/);
  assert.match(fullPage, /<a class="btn primary" href="\/enrol\?[^"]*">Back to linking<\/a>/);
  const replacing = await enrolPhone(env, ids[0]);
  assert.equal((owners.get("user_owner1")!.rows.get("phones") as string[]).length, 10);
  assert.ok((owners.get("user_owner1")!.rows.get("phones") as string[]).includes(replacing));
});
