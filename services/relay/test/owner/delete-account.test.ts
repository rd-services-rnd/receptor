import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath } from "../../src/api/owner-api.ts";
import { parseRevokeAppleSignInRequest } from "../../src/api/request-input.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { buildWorld, ownerCookie, worker } from "../support/gateway-world.ts";
import { type Browser, buildFakeClerk, buildSignedOutReply, type FakeElement, openPage } from "../support/fake-browser.ts";

function el(browser: Browser, id: string): FakeElement {
  return browser.elements.get(id)!;
}

async function readDeletePage(): Promise<string> {
  const { env } = await buildWorld();
  const ask = async (path: string) => worker.fetch(new Request(GATEWAY_ORIGIN + path, { headers: { Cookie: await ownerCookie("user_owner1", { label: "owner@example.com" }) } }), env as never);
  const redirect = await ask("/?delete-account=1");
  assert.deepEqual([redirect.status, redirect.headers.get("Location")], [302, "/delete-account"]);
  return (await ask("/delete-account")).text();
}

function buildDeletingClerk(userId: string | null, deleteUser: () => Promise<void>) {
  const clerk = buildFakeClerk(userId);
  if (clerk.user) Object.assign(clerk.user, { delete: deleteUser });
  return clerk;
}

test("the deletion link needs a sign-in and comes back to itself", async () => {
  const { env } = await buildWorld();
  for (const path of ["/?delete-account=1", "/delete-account"]) {
    const redirect = await worker.fetch(new Request(GATEWAY_ORIGIN + path), env as never);
    assert.equal(redirect.status, 302, path);
    assert.equal(new URL(redirect.headers.get("Location")!, GATEWAY_ORIGIN).searchParams.get("next"), path);
  }
});

test("the account is deleted only after the button is pressed, then the relay session ends", async () => {
  const html = await readDeletePage();
  assert.match(html, /owner@example\.com will be deleted\. You can't undo this\./);
  assert.match(html, /Apps that use your Receptor address will lose access to your phones\./);
  assert.match(html, /Apps connected another way stay connected\. Disconnect those in Receptor\./);
  assert.doesNotMatch(html, /phones are unlinked/);
  let deleted = 0;
  const browser = openPage(html, buildDeletingClerk("user_owner1", async () => {
    assert.deepEqual(browser.fetched, [ApiPath.RevokeAppleSignIn]);
    deleted++;
  }), buildSignedOutReply);
  assert.equal(el(browser, "delete-account").disabled, true);
  await browser.start();
  assert.equal(el(browser, "delete-account").disabled, false);
  assert.equal(deleted, 0);
  await el(browser, "delete-account").click();
  assert.equal(deleted, 1);
  assert.deepEqual(browser.sent.map(({ url, init }) => [url, init.method]), [[ApiPath.RevokeAppleSignIn, "POST"], ["/signout", "POST"]]);
  assert.notEqual(parseRevokeAppleSignInRequest(browser.sent[0].init.body!), null);
  assert.equal(el(browser, "delete-title").textContent, "Account deleted");
  assert.match(el(browser, "delete-body").textContent, /Apps connected another way stay connected until you disconnect them in Receptor\./);
});

test("the account is still deleted when removing Sign in with Apple can't be reached", async () => {
  let deleted = 0;
  const browser = openPage(await readDeletePage(), buildDeletingClerk("user_owner1", async () => { deleted++; }),
    (url) => url === ApiPath.RevokeAppleSignIn ? Promise.reject(new Error("offline")) : buildSignedOutReply());
  await browser.start();
  await el(browser, "delete-account").click();
  assert.equal(deleted, 1);
  assert.equal(el(browser, "delete-title").textContent, "Account deleted");
});

test("the deletion page never deletes a different account from the one signed in to Receptor", async () => {
  const html = await readDeletePage();
  for (const userId of ["user_other", null]) {
    let deleted = 0;
    const browser = openPage(html, buildDeletingClerk(userId, async () => { deleted++; }), buildSignedOutReply);
    await browser.start();
    await el(browser, "delete-account").click();
    assert.equal(deleted, 0);
    assert.equal(el(browser, "delete-account").disabled, true);
    assert.deepEqual(browser.replacedWith, ["/signin?next=%2Fdelete-account"]);
  }
});

test("a deletion that fails keeps the relay session and lets the owner try again", async () => {
  const browser = openPage(await readDeletePage(), buildDeletingClerk("user_owner1", () => Promise.reject(new Error("verification needed"))), buildSignedOutReply);
  await browser.start();
  await el(browser, "delete-account").click();
  assert.equal(el(browser, "delete-status").textContent, "Sign out and sign in again, then try deleting your account.");
  assert.equal(el(browser, "delete-account").disabled, false);
  assert.deepEqual(browser.fetched, [ApiPath.RevokeAppleSignIn]);
});
