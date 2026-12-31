import { test } from "node:test";
import assert from "node:assert/strict";
import { AUTH_HEADERS, expectedAuthPage } from "../support/expected-auth-page.ts";
import { AUTH_PAGE_STYLE } from "../../src/owner/auth-page-style.ts";
import { TOKEN_STYLES } from "../../client/bundler/token-styles.ts";
import { buildEnrolPage, buildMessagePage, buildSignInPage, SIGNED_OUT_COOKIE } from "../../src/owner/owner-pages.ts";
import { buildAccountFullPage, buildEnrolFormPage, buildLinkFormPage } from "../../src/owner/phone-choice-pages.ts";
import { DARK_TOKENS, FACE, LIGHT_TOKENS, MONO, RECEPTOR_MARK } from "../../src/shared/theme-tokens.ts";
import { ISSUER, JWKS_URL } from "../support/owner-jwt.ts";
import { publishableKey } from "../support/gateway-world.ts";
import { type Browser, buildFakeClerk, openPage, reply } from "../support/fake-browser.ts";

const SIGN_IN = { issuer: ISSUER, jwksUrl: JWKS_URL, publishableKey };
const SIGN_IN_NONCE = "0123456789abcdef0123456789abcdef";
const ENROL_ACTION = "/enrol?challenge=c&x=1";
const MESSAGE_CSP = "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'";
const REPLACE_PHONE_WARNING = "Replacing a phone unlinks the old phone. Its agents must connect again.";

test("dashboard and auth pages share one source of truth for Receptor tokens, fonts and mark", () => {
  for (const style of [TOKEN_STYLES, AUTH_PAGE_STYLE]) {
    assert.ok(style.includes(LIGHT_TOKENS));
    assert.ok(style.includes(DARK_TOKENS));
    assert.ok(style.includes(FACE));
    assert.ok(style.includes(MONO));
  }
});

test("sign-in page renders the Receptor card, Clerk setup and a spinner before it sends the token", async () => {
  const res = buildSignInPage({ issuer: ISSUER, jwksUrl: JWKS_URL, publishableKey }, "/enrol", "0123456789abcdef0123456789abcdef");
  assert.equal(res.status, 200);
  const html = await res.text();
  assert.ok(html.includes(`<main class="card"><div class="brand">${RECEPTOR_MARK}<span>Receptor</span></div><h1>Sign in or sign up</h1>\n<div id="sign-in-status"`));
  assert.match(html, /id="sign-in-status"[^>]*><span class="spinner"[^>]*><\/span><span id="sign-in-status-text">Loading sign-in…<\/span>/);
});

test("phone choices say each phone's state in words alone, with no dot beside them", async () => {
  const res = buildEnrolFormPage(ENROL_ACTION, { label: "owner@example.com", canChange: true }, [
    { id: "111111111111", name: "Pixel 9", state: "Connected" },
    { id: "222222222222", name: "Pixel 8", state: "Disconnected since 1 Dec 2026, 12:00 UTC" },
  ]);
  assert.equal(res.headers.get("content-security-policy"), MESSAGE_CSP);
  const html = await res.text();
  assert.ok(html.includes("<title>Link this phone · Receptor</title>"));
  assert.ok(html.includes(`<h1>Link this phone</h1><p class="lead">It will be linked to owner@example.com.</p>`));
  assert.ok(html.includes(`<form method="post" action="/enrol?challenge=c&amp;x=1">`));
  assert.ok(html.includes(`<form method="post" action="/other-account"><input type="hidden" name="next" value="/enrol?challenge=c&amp;x=1">`));
  assert.ok(html.includes(`<p class="field-note">${REPLACE_PHONE_WARNING}</p>`));
  assert.match(html, /<input type="radio" name="link" value="new" required>.*Add a new phone/);
  assert.match(html, /<input type="radio" name="link" value="111111111111">.*Replace Pixel 9.*Connected/);
  assert.ok(html.includes(`<input type="radio" name="link" value="222222222222"><span class="choice-body"><span class="choice-title">Replace Pixel 8</span><span class="choice-sub">Disconnected since 1 Dec 2026, 12:00 UTC</span></span></label>`));
  assert.doesNotMatch(html, /<input[^>]*\bchecked\b/);
});

test("enrol complete, link form, message and account-full pages share the Receptor card frame and strict CSP", async () => {
  const enrol = buildEnrolPage("app.receptor.broker://enrol?enrolGrant=g");
  assert.equal(enrol.headers.get("content-security-policy"), MESSAGE_CSP);
  const enrolHtml = await enrol.text();
  assert.ok(enrolHtml.includes(`<main class="card"><div class="brand">${RECEPTOR_MARK}<span>Receptor</span></div>`));
  assert.ok(enrolHtml.includes(`<p class="lead">This link works once and expires in 10 minutes.</p>`));
  assert.ok(enrolHtml.includes(`<a class="btn primary" href="app.receptor.broker://enrol?enrolGrant=g">Open Receptor</a>`));

  const link = buildLinkFormPage([
    { id: "111111111111", name: "Pixel 9", state: "Connected" },
    { id: "222222222222", name: "Pixel 8", state: "Not connected yet" },
  ]);
  assert.equal(link.headers.get("content-security-policy"), MESSAGE_CSP);
  const linkHtml = await link.text();
  assert.match(linkHtml, /placeholder="XXXX-XXXX-XXXX"/);
  assert.match(linkHtml, /<input type="radio" name="link" value="new" required>/);
  assert.match(linkHtml, /<input type="radio" name="link" value="111111111111">.*Connected/);
  assert.ok(linkHtml.includes(`<input type="radio" name="link" value="222222222222"><span class="choice-body"><span class="choice-title">Replace Pixel 8</span><span class="choice-sub">Not connected yet</span></span></label>`));
  assert.doesNotMatch(linkHtml, /<input[^>]*\bchecked\b/);
  assert.match(linkHtml, /<button class="btn primary" type="submit">Link<\/button>/);
  assert.ok(linkHtml.includes(`<p class="lead">Get a link code in Receptor on your phone.</p>`));
  assert.ok(linkHtml.includes(`<label class="field-label" for="link-code">Link code</label>`));
  assert.ok(linkHtml.includes(`</div><p class="field-note">${REPLACE_PHONE_WARNING}</p></fieldset>`));

  const firstLinkHtml = await buildLinkFormPage([]).text();
  assert.doesNotMatch(firstLinkHtml, /<fieldset|Replacing a phone/);

  assert.match(await buildAccountFullPage(409).text(), /<a class="btn primary" href="\/link">Back to linking<\/a>/);

  for (const res of [buildMessagePage(409, "No phone linked", "No phone."), buildAccountFullPage(409)]) {
    assert.equal(res.headers.get("content-security-policy"), MESSAGE_CSP);
    assert.ok((await res.text()).includes(`<main class="card"><div class="brand">${RECEPTOR_MARK}<span>Receptor</span></div>`));
  }
});

const expectedPages = [
  expectedAuthPage("Link this phone", `
<form method="post" action="/enrol?challenge=c&amp;x=1"><input type="hidden" name="link" value="new"><div class="actions"><button class="btn primary" type="submit">Link</button></div></form>`),
  expectedAuthPage("Link this phone", `<p class="lead">It will be linked to owner&amp;co@example.com.</p>
<form method="post" action="/enrol?challenge=c&amp;x=1"><fieldset class="choices-group"><legend class="field-label">How to link this phone</legend><div class="choice-list">
<label class="choice"><input type="radio" name="link" value="new" required><span class="choice-body"><span class="choice-title">Add a new phone</span></span></label>
<label class="choice"><input type="radio" name="link" value="111111111111"><span class="choice-body"><span class="choice-title">Replace Pixel &lt;9&gt;</span><span class="choice-sub">Connected</span></span></label>
<label class="choice"><input type="radio" name="link" value="222222222222"><span class="choice-body"><span class="choice-title">Replace Phone ending 2222</span><span class="choice-sub">Disconnected since 1 Dec 2026, 12:00 UTC</span></span></label>
</div><p class="field-note">Replacing a phone unlinks the old phone. Its agents must connect again.</p></fieldset><div class="actions"><button class="btn primary" type="submit">Link</button></div></form>`),
  expectedAuthPage("Link your phone", `
<p class="lead">Get a link code in Receptor on your phone.</p>
<form method="post" action="/link"><div class="field"><label class="field-label" for="link-code">Link code</label><input id="link-code" class="code-input" name="code" placeholder="XXXX-XXXX-XXXX" autocomplete="one-time-code" autocapitalize="characters" spellcheck="false" required></div><input type="hidden" name="link" value="new"><div class="actions"><button class="btn primary" type="submit">Link</button></div></form>`),
  expectedAuthPage("Link your phone", `
<p class="lead">Get a link code in Receptor on your phone.</p>
<form method="post" action="/link"><div class="field"><label class="field-label" for="link-code">Link code</label><input id="link-code" class="code-input" name="code" placeholder="XXXX-XXXX-XXXX" autocomplete="one-time-code" autocapitalize="characters" spellcheck="false" required></div><fieldset class="choices-group"><legend class="field-label">How to link this phone</legend><div class="choice-list">
<label class="choice"><input type="radio" name="link" value="new" required><span class="choice-body"><span class="choice-title">Add a new phone</span></span></label>
<label class="choice"><input type="radio" name="link" value="111111111111"><span class="choice-body"><span class="choice-title">Replace Pixel &amp; 9</span><span class="choice-sub">Connected</span></span></label>
<label class="choice"><input type="radio" name="link" value="222222222222"><span class="choice-body"><span class="choice-title">Replace Phone ending 2222</span><span class="choice-sub">Not connected yet</span></span></label>
</div><p class="field-note">Replacing a phone unlinks the old phone. Its agents must connect again.</p></fieldset><div class="actions"><button class="btn primary" type="submit">Link</button></div></form>`),
];

test("enrol and link forms show the expected choices, headers and escaped names", async () => {
  const pages = [
    buildEnrolFormPage(ENROL_ACTION, { label: null, canChange: false }, []),
    buildEnrolFormPage(ENROL_ACTION, { label: "owner&co@example.com", canChange: false }, [
      { id: "111111111111", name: "Pixel <9>", state: "Connected" },
      { id: "222222222222", name: "Phone ending 2222", state: "Disconnected since 1 Dec 2026, 12:00 UTC" },
    ]),
    buildLinkFormPage([]),
    buildLinkFormPage([
      { id: "111111111111", name: "Pixel & 9", state: "Connected" },
      { id: "222222222222", name: "Phone ending 2222", state: "Not connected yet" },
    ]),
  ];
  assert.equal(pages.length, expectedPages.length);
  for (const [index, res] of pages.entries()) {
    assert.equal(res.status, 200);
    assert.deepEqual([...res.headers].sort(), AUTH_HEADERS);
    assert.equal(await res.text(), expectedPages[index]);
  }
});

type ClerkListener = (event: { user: { id: string } | null }) => void;

interface SignInPage {
  browser: Browser;
  mounted: number;
  loadOptions: unknown[];
  mountOptions: unknown[];
  listeners: ClerkListener[];
}

async function openSignInPage(userId: string | null, readToken: () => Promise<string>, pageUrl?: string): Promise<SignInPage> {
  const html = await buildSignInPage(SIGN_IN, "/enrol", SIGN_IN_NONCE).text();
  const page = { loadOptions: [] as unknown[], mountOptions: [] as unknown[], listeners: [] as ClerkListener[] };
  const clerk = Object.assign(buildFakeClerk(userId), {
    session: { getToken: readToken },
    load: async (options: unknown) => { page.loadOptions.push(JSON.parse(JSON.stringify(options))); },
    mountSignIn: (_mount: unknown, options: unknown) => { page.mountOptions.push(JSON.parse(JSON.stringify(options))); },
    addListener: (listener: ClerkListener) => { page.listeners.push(listener); },
  });
  const browser = openPage(html, clerk, () => reply(404, "none"), {}, pageUrl);
  await browser.start();
  return { browser, mounted: page.mountOptions.length, loadOptions: page.loadOptions, mountOptions: page.mountOptions, listeners: page.listeners };
}

function findShown(browser: Browser): string[] {
  return ["sign-in-status", "sign-in-failure", "sign-in"].filter((id) => browser.elements.get(id)?.hidden === false);
}

function findSent(browser: Browser): { submitCount: number; token: string } {
  return { submitCount: browser.elements.get("sign-in-form")!.submitCount, token: browser.elements.get("sign-in-token")!.value };
}

function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0));
}

test("a signed-in owner on the sign-in page sends the token to the relay once, with the page to go back to", async () => {
  const { browser, mounted } = await openSignInPage("user_owner1", async () => "token");
  assert.deepEqual(findShown(browser), ["sign-in-status"]);
  assert.deepEqual(findSent(browser), { submitCount: 1, token: "token" });
  assert.deepEqual(browser.replacedWith, []);
  assert.equal(mounted, 0);
});

test("when the session token can't be read, the sign-in page stops continuing, says so and goes on after Try again", async () => {
  let readToken: () => Promise<string> = () => Promise.reject(new Error("offline"));
  const { browser } = await openSignInPage("user_owner1", () => readToken());
  assert.deepEqual(findShown(browser), ["sign-in-failure", "sign-in"]);
  assert.equal(findSent(browser).submitCount, 0);

  readToken = async () => "token";
  await browser.elements.get("sign-in-retry")!.click();
  assert.deepEqual(findShown(browser), ["sign-in-status"]);
  assert.deepEqual(findSent(browser), { submitCount: 1, token: "token" });
});

test("when the token can't be read after signing in with the widget, the widget comes back and the next sign-in goes on", async () => {
  let readToken: () => Promise<string> = () => Promise.reject(new Error("offline"));
  const { browser, mounted, listeners } = await openSignInPage(null, () => readToken());
  assert.equal(mounted, 1);
  assert.deepEqual(findShown(browser), ["sign-in"]);

  for (const listener of listeners) listener({ user: { id: "user_owner1" } });
  await settle();
  assert.deepEqual(findShown(browser), ["sign-in-failure", "sign-in"]);
  assert.equal(findSent(browser).submitCount, 0);

  readToken = async () => "token";
  for (const listener of listeners) listener({ user: { id: "user_owner1" } });
  await settle();
  assert.deepEqual(findShown(browser), ["sign-in-status"]);
  assert.deepEqual(findSent(browser), { submitCount: 1, token: "token" });
});

test("after signing out of the relay, the sign-in page ends the Clerk session once instead of signing straight back in", async () => {
  const clerk = Object.assign(buildFakeClerk("user_owner1"), { mountSignIn() {}, addListener() {} });
  const browser = openPage(await buildSignInPage(SIGN_IN, "/enrol", SIGN_IN_NONCE).text(), clerk, () => reply(404, "none"));
  browser.cookies.push(`${SIGNED_OUT_COOKIE}=1`);
  await browser.start();
  assert.equal(clerk.signedOut, true);
  assert.equal(findSent(browser).submitCount, 0);
  assert.deepEqual(findShown(browser), ["sign-in"]);
  assert.equal(browser.cookies.at(-1), `${SIGNED_OUT_COOKIE}=; Path=/; Max-Age=0; Secure; SameSite=Lax`);
});

test("a new account is made on the sign-in page itself, and every way in comes back to the page that was asked for", async () => {
  const page = "/signin?next=%2Fenrol%3Fchallenge%3Dc";
  for (const clerkStep of ["", "#/sso-callback", "#/create/continue"]) {
    const { loadOptions, mountOptions } = await openSignInPage(null, async () => "token", `https://relay.example${page}${clerkStep}`);
    const [{ signInUrl }] = loadOptions as { signInUrl: string }[];
    const [mounted] = mountOptions as { forceRedirectUrl: string; signUpForceRedirectUrl: string; signUpUrl?: string }[];
    assert.deepEqual([signInUrl, mounted.forceRedirectUrl, mounted.signUpForceRedirectUrl], [page, page, page], clerkStep);
    assert.equal(mounted.signUpUrl, undefined);
  }
});

test("Clerk's sign-in fills the card's width with no card of its own, hides only its first heading and takes the theme's colours", async () => {
  const { mountOptions } = await openSignInPage(null, async () => "token");
  const [{ appearance }] = mountOptions as { appearance: { variables: Record<string, string>; elements: Record<string, Record<string, unknown>> } }[];
  const { rootBox, cardBox, card, footer } = appearance.elements;
  assert.deepEqual([rootBox.width, cardBox.width, cardBox.maxWidth], ["100%", "100%", "100%"]);
  for (const box of [cardBox, card, footer]) assert.deepEqual([box.border, box.boxShadow, box.background, box.overflow], ["none", "none", "none", "visible"]);
  assert.equal(card.margin, 0);
  assert.deepEqual(cardBox["&.cl-signIn-start .cl-header"], { display: "none" });
  const colours = Object.entries(appearance.variables).filter(([name]) => name.startsWith("color"));
  assert.ok(colours.length > 0);
  for (const [name, value] of colours) {
    const token = /^var\((--[a-z0-9-]+)\)$/.exec(value)?.[1];
    assert.ok(token !== undefined && LIGHT_TOKENS.includes(`${token}:`) && DARK_TOKENS.includes(`${token}:`), name);
  }
});

test("message recovery actions escape their labels and destinations", async () => {
  const html = await buildMessagePage(400, "Can't link", "Try again.", { href: "/link?x=1&y=2", label: "Link <phone>" }).text();
  assert.match(html, /href="\/link\?x=1&amp;y=2">Link &lt;phone&gt;<\/a>/);
});

test("sign-in shows loading and offers retry when the form cannot load", async () => {
  let shouldFail = true;
  let mounts = 0;
  const clerk = Object.assign(buildFakeClerk(null), {
    async load() { if (shouldFail) throw new Error("offline"); },
    mountSignIn() { mounts += 1; },
    addListener() {},
  });
  const browser = openPage(await buildSignInPage(SIGN_IN, "/enrol", SIGN_IN_NONCE).text(), clerk, () => reply(404, "none"));
  assert.equal(browser.elements.get("sign-in-status")!.hidden, false);
  await browser.start();
  assert.equal(browser.elements.get("sign-in-load-failure")!.hidden, false);
  assert.equal(browser.elements.get("sign-in-status")!.hidden, true);
  assert.equal(browser.elements.get("sign-in")!.hidden, true);
  shouldFail = false;
  await browser.elements.get("sign-in-load-retry")!.click();
  assert.deepEqual(browser.replacedWith, ["reload"]);
  assert.equal(mounts, 0);
});
