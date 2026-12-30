import { test } from "node:test";
import assert from "node:assert/strict";
import { createSetKey } from "../../src/sets/set-seal.ts";
import { type OwnerDO } from "../support/durable-objects.ts";
import { GATEWAY_ORIGIN, ISSUER } from "../support/owner-jwt.ts";
import { buildWorld, ownerCookie, phoneId, postLink, publishableKey, requestLinkCode, worker } from "../support/gateway-world.ts";

const authorizePath = "/authorize?response_type=code&client_id=c&redirect_uri=https://client.example/cb&state=s1&code_challenge=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa&code_challenge_method=S256";

test("an owner links a phone with the code it shows, and an unconfigured set key cannot fall back to phone sign-in", async () => {
  const { env, phone } = await buildWorld();
  const issued = await requestLinkCode(env);
  assert.equal(issued.status, 200);
  const { code, expiresInSeconds } = await issued.json() as { code: string; expiresInSeconds: number };
  assert.match(code, /^[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}$/);
  assert.equal(expiresInSeconds, 600);

  const linked = await postLink(env, code.toLowerCase(), await ownerCookie());
  assert.equal(linked.status, 200);

  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${authorizePath}`, { headers: { Cookie: await ownerCookie() } }), env as never);
  assert.equal(res.status, 503);
  assert.equal(phone.frames.length, 0);
});

test("sign-in with no owner session sends the owner to sign in first and reaches no phone", async () => {
  const { env, reached } = await buildWorld();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${authorizePath}`), env as never);
  assert.equal(res.status, 302);
  const to = new URL(res.headers.get("location")!, GATEWAY_ORIGIN);
  assert.equal(to.pathname, "/signin");
  assert.equal(to.searchParams.get("next"), authorizePath);
  assert.deepEqual(reached, []);
  const forged = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${authorizePath}`, { headers: { Cookie: await ownerCookie("user_owner1", { signingKey: "another-key" }) } }), env as never);
  assert.equal(forged.status, 302);
  assert.deepEqual(reached, []);
});

test("a sign-in that came back without a session shows a page instead of going round again", async () => {
  const { env } = await buildWorld();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${authorizePath}`, { headers: { Cookie: "__Host-receptor-attempt=1" } }), env as never);
  assert.equal(res.status, 401);
  const html = await res.text();
  assert.ok(html.includes(`<p class="lead">If it fails again, check that your browser allows cookies for this site.</p>`));
  assert.equal(html.match(/Try signing in again/g)?.length, 1);
  assert.ok(html.includes(`href="${GATEWAY_ORIGIN}/signin?next=${encodeURIComponent(authorizePath)}">Try signing in again</a>`));
});

test("an account with no linked phone is told how to link one", async () => {
  const { env, reached } = await buildWorld();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${authorizePath}`, { headers: { Cookie: await ownerCookie("user_nophone") } }), env as never);
  assert.equal(res.status, 409);
  const html = await res.text();
  assert.ok(html.includes("<h1>No phones linked</h1>"));
  assert.ok(!html.includes(`class="lead"`));
  assert.ok(html.includes(`href="/link">Link a phone</a>`));
  assert.deepEqual(reached, []);
});

test("the sign-in page's policy lets Clerk, its Cloudflare challenge and Clerk Protect load, connect and frame", async () => {
  const { env } = await buildWorld();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/signin?next=${encodeURIComponent("/enrol")}`), env as never);
  assert.equal(res.status, 200);
  const policy = res.headers.get("content-security-policy")!;
  const nonce = /'nonce-([0-9a-f]{32})'/.exec(policy)![1];
  const directives = Object.fromEntries(policy.split("; ").map((d) => [d.split(" ")[0], d]));
  assert.equal(directives["script-src"], `script-src 'nonce-${nonce}' ${ISSUER} https://challenges.cloudflare.com https://*.protect.clerk.com`);
  assert.equal(directives["connect-src"], `connect-src ${ISSUER} https://*.protect.clerk.com:*`);
  assert.equal(directives["frame-src"], "frame-src https://challenges.cloudflare.com https://*.protect.clerk.com");
  assert.equal(directives["worker-src"], "worker-src 'self' blob:");
  assert.equal(directives["img-src"], "img-src https://img.clerk.com data:");
});

test("the sign-in page loads Clerk's UI bundle with its nonce and hands it to Clerk, so the sign-in widget can mount", async () => {
  const { env } = await buildWorld();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/signin?next=${encodeURIComponent("/enrol")}`), env as never);
  const nonce = /'nonce-([0-9a-f]{32})'/.exec(res.headers.get("content-security-policy")!)![1];
  const html = await res.text();
  assert.match(html, new RegExp(`<script nonce="${nonce}" async crossorigin="anonymous" src="${ISSUER}/npm/@clerk/ui@1\\.43\\.0/dist/ui\\.browser\\.js"></script>`));
  assert.ok(html.includes("await clerk.load({ signInUrl: returnUrl, ui: { ClerkUI: window.__internal_ClerkUICtor } });"));
});

test("the sign-in page loads Clerk from the configured instance and returns only to a gateway page", async () => {
  const { env } = await buildWorld();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/signin?next=${encodeURIComponent(authorizePath)}`), env as never);
  assert.equal(res.status, 200);
  const html = await res.text();
  assert.match(html, new RegExp(`src="${ISSUER}/npm/@clerk/clerk-js@6\\.44\\.0/dist/clerk\\.browser\\.js"`));
  assert.match(html, new RegExp(`data-clerk-publishable-key="${publishableKey}"`));
  assert.ok(html.includes(`<form id="sign-in-form" method="post" action="/signin" hidden><input type="hidden" name="next" value="${authorizePath.replaceAll("&", "&amp;")}">`));
  assert.match(res.headers.get("content-security-policy") ?? "", /frame-ancestors 'none'/);
  for (const next of ["https://evil.example/authorize", "//evil.example/authorize", "/mcp", "/signin"]) {
    const refused = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/signin?next=${encodeURIComponent(next)}`), env as never);
    assert.equal(refused.status, 400, next);
    assert.match(await refused.text(), /<h1>Can't sign in<\/h1><p class="lead">This sign-in link is incomplete\. Start again from the app or page that sent you here\.<\/p><\/main>/);
  }
});

test("linking refuses a post from another site, a wrong code and a missing session", async () => {
  const { env, owners } = await buildWorld();
  const { code } = await (await requestLinkCode(env)).json() as { code: string };
  const crossSite = await postLink(env, code, await ownerCookie(), "https://evil.example");
  assert.equal(crossSite.status, 403);
  assert.match(await crossSite.text(), /<h1>Nothing changed<\/h1><p class="lead">This request didn't come from a Receptor page\. Open the page again and try once more\.<\/p>/);
  const signedOut = await postLink(env, code, "");
  assert.deepEqual([signedOut.status, signedOut.headers.get("location")], [302, "/signin?next=%2Flink"]);
  const wrong = await postLink(env, "0000-0000-0000", await ownerCookie());
  assert.equal(wrong.status, 400);
  assert.match(await wrong.text(), /wrong, expired or already used/);
  assert.deepEqual(owners.get("user_owner1")?.rows.get("phones") ?? [], []);
  assert.equal((await postLink(env, code, await ownerCookie())).status, 200);
});

test("relinking a phone to another account removes it from the first", async () => {
  const { env, owners, phoneRows } = await buildWorld();
  await postLink(env, ((await (await requestLinkCode(env)).json()) as { code: string }).code, await ownerCookie("user_first"));
  await postLink(env, ((await (await requestLinkCode(env)).json()) as { code: string }).code, await ownerCookie("user_second"));
  assert.deepEqual(owners.get("user_first")!.rows.get("phones") ?? [], []);
  assert.deepEqual(owners.get("user_second")!.rows.get("phones"), [phoneId]);
  assert.equal(phoneRows.rows.get("owner"), "user_second");
});

test("a phone asks for a link code only with its own secret", async () => {
  const { env } = await buildWorld();
  const wrong = await worker.fetch(new Request("https://api.example.test/v1/phone/link-code", { method: "POST", headers: { Authorization: `Bearer ${phoneId}.${"cd".repeat(32)}` } }), env as never);
  assert.equal(wrong.status, 401);
  const unconfigured = await requestLinkCode({ ...env, GATEWAY_ROUTE_KEY: undefined });
  assert.equal(unconfigured.status, 404);
});

test("owner pages answer that sign-in isn't available when Clerk isn't configured", async () => {
  const { env, reached } = await buildWorld();
  for (const path of [authorizePath, "/authorize/wait?id=p1", "/link", "/signin?next=%2Flink"]) {
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`), { ...env, CLERK_ISSUER: undefined } as never);
    assert.equal(res.status, 503, path);
    assert.match(await res.text(), /<h1>Sign-in isn't available<\/h1><p class="lead">Try again later\.<\/p>/, path);
  }
  assert.deepEqual(reached, []);
});

test("registration answers with a signed client document that the gateway serves back unchanged", async () => {
  const { env, reached } = await buildWorld();
  const metadata = { client_name: "Claude", redirect_uris: ["https://claude.ai/api/mcp/auth_callback", "http://localhost:6274/callback"] };
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/register`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(metadata) }), env as never);
  assert.equal(res.status, 201);
  const registered = await res.json() as Record<string, unknown>;
  const clientId = registered.client_id as string;
  assert.ok(clientId.startsWith(`${GATEWAY_ORIGIN}/clients/`));
  assert.deepEqual(registered.redirect_uris, metadata.redirect_uris);
  assert.equal(registered.token_endpoint_auth_method, "none");
  const served = await worker.fetch(new Request(clientId), env as never);
  assert.equal(served.status, 200);
  const document = await served.json() as Record<string, unknown>;
  assert.equal(document.client_id, clientId);
  assert.equal(document.client_name, "Claude");
  assert.deepEqual(document.redirect_uris, metadata.redirect_uris);
  const tampered = clientId.replace(/\.([0-9a-f]+)$/, (_, sig: string) => `.${sig.startsWith("a") ? "b" : "a"}${sig.slice(1)}`);
  assert.equal((await worker.fetch(new Request(tampered), env as never)).status, 404);
  assert.deepEqual(reached, []);
});

test("registration refuses metadata the phone could never use", async () => {
  const { env } = await buildWorld();
  for (const body of [
    "not json",
    JSON.stringify({ redirect_uris: [] }),
    JSON.stringify({ redirect_uris: ["http://example.com/cb"] }),
    JSON.stringify({ redirect_uris: ["javascript:alert(1)"] }),
    JSON.stringify({ redirect_uris: "https://a.example/cb" }),
    JSON.stringify({ client_name: 7, redirect_uris: ["https://a.example/cb"] }),
    JSON.stringify({ redirect_uris: Array.from({ length: 11 }, (_, i) => `https://a.example/${i}`) }),
  ]) {
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/register`, { method: "POST", body }), env as never);
    assert.equal(res.status, 400, body);
  }
});

test("discovery names the gateway as the sign-in server for its own MCP address", async () => {
  const { env } = await buildWorld();
  const server = await (await worker.fetch(new Request(`${GATEWAY_ORIGIN}/.well-known/oauth-authorization-server`), env as never)).json() as Record<string, unknown>;
  assert.equal(server.issuer, GATEWAY_ORIGIN);
  assert.equal(server.authorization_endpoint, `${GATEWAY_ORIGIN}/authorize`);
  assert.equal(server.token_endpoint, `${GATEWAY_ORIGIN}/token`);
  assert.equal(server.registration_endpoint, `${GATEWAY_ORIGIN}/register`);
  assert.equal(server.client_id_metadata_document_supported, true);
  assert.deepEqual(server.code_challenge_methods_supported, ["S256"]);
  const resource = await (await worker.fetch(new Request(`${GATEWAY_ORIGIN}/.well-known/oauth-protected-resource/mcp`), env as never)).json() as Record<string, unknown>;
  assert.equal(resource.resource, `${GATEWAY_ORIGIN}/mcp`);
  assert.deepEqual(resource.authorization_servers, [GATEWAY_ORIGIN]);
  const challenge = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/mcp`, { method: "POST", body: "{}" }), env as never);
  assert.equal(challenge.status, 401);
  assert.equal(challenge.headers.get("www-authenticate"), `Bearer error="invalid_token", resource_metadata="${GATEWAY_ORIGIN}/.well-known/oauth-protected-resource/mcp"`);
});

test("an account that keeps typing wrong codes is held off, even when it then has the right one", async () => {
  const { env, owners } = await buildWorld();
  const { code } = await (await requestLinkCode(env)).json() as { code: string };
  for (let i = 0; i < 5; i++) assert.equal((await postLink(env, "0000-0000-0000", await ownerCookie())).status, 400);
  const held = await postLink(env, code, await ownerCookie());
  assert.equal(held.status, 429);
  assert.match(await held.text(), /Too many link attempts/);
  assert.ok(Number(held.headers.get("retry-after")) > 0);
  assert.deepEqual(owners.get("user_owner1")!.rows.get("phones") ?? [], []);
});

test("an account whose link arrived after the phone moved on can't reach the phone, and opening the approval page writes nothing", async () => {
  const { env, phone, owners } = await buildWorld();
  await postLink(env, ((await (await requestLinkCode(env)).json()) as { code: string }).code, await ownerCookie("user_first"));
  await postLink(env, ((await (await requestLinkCode(env)).json()) as { code: string }).code, await ownerCookie("user_second"));
  const first = (env.OWNER as { get: (n: string) => InstanceType<typeof OwnerDO> }).get("user_first");
  await first.addPhoneInPlaceOf(phoneId, null);
  Object.assign(env, { DEVICE_SET_KEY: createSetKey(), AGENT_SET: {} });
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${authorizePath}`, { headers: { Cookie: await ownerCookie("user_first") } }), env as never);
  assert.equal(res.status, 409);
  assert.deepEqual(phone.frames, []);
  assert.deepEqual(owners.get("user_first")!.rows.get("phones"), [phoneId]);
  const second = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${authorizePath}`, { headers: { Cookie: await ownerCookie("user_second") } }), env as never);
  assert.equal(second.status, 200);
});

test("wrong codes sent in parallel are held off after five tries, before any code is looked up", async () => {
  const { env, linkCodes } = await buildWorld();
  const codes = linkCodes.get("link-codes");
  let lookups = 0;
  const takeCode = codes.takeCode.bind(codes);
  codes.takeCode = async (code: string) => { lookups++; await new Promise((r) => setTimeout(r, 5)); return takeCode(code); };
  const cookie = await ownerCookie();
  const replies = await Promise.all(Array.from({ length: 20 }, () => postLink(env, "0000-0000-0000", cookie)));
  assert.equal(replies.filter((r) => r.status === 429).length, 15);
  assert.equal(lookups, 5);
});
