import { test } from "node:test";
import assert from "node:assert/strict";
import { buildOverLimitReply, OverLimit } from "../../src/gateway/retry-reply.ts";
import { PHONE_ANSWER_MAX_BYTES } from "../../src/gateway/phone-reply-text.ts";
import { namespace, phoneId, worker } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { FilePhone, okHead, routed, setUp, TOKEN, UPLOAD_CAP, UPLOAD_LIMIT_SENTENCE } from "../support/file-link-world.ts";

test("a too-large upload says the limit in words, as a page to a browser and as text to anything else", async () => {
  const { env } = await setUp();
  const url = `${GATEWAY_ORIGIN}/u/${await routed()}`;
  const body = new Uint8Array(UPLOAD_CAP + 1);
  const page = await worker.fetch(new Request(url, { method: "POST", headers: { Accept: "text/html,application/xhtml+xml" }, body }), env as never);
  assert.equal(page.status, 413);
  assert.match(page.headers.get("content-type")!, /^text\/html/);
  const html = await page.text();
  assert.match(html, /File too large/);
  assert.ok(html.includes(UPLOAD_LIMIT_SENTENCE), html);
  const text = await worker.fetch(new Request(url, { method: "PUT", body }), env as never);
  assert.equal(text.status, 413);
  assert.equal(await text.text(), `${UPLOAD_LIMIT_SENTENCE} Send a smaller file.\n`);
});

test("a person who opens a file link over its limit in a browser gets a page that says when to try again, with Retry-After kept", async () => {
  const { env } = await setUp();
  env.PHONE = namespace(() => ({ fetch: async () => buildOverLimitReply(OverLimit.FileLinks, 5 * 3600 + 600) }));
  for (const path of [`/f/${await routed()}/a.txt`, `/u/${await routed()}`]) {
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`, { headers: { Accept: "text/html" } }), env as never);
    assert.equal(res.status, 429, path);
    assert.equal(res.headers.get("retry-after"), String(5 * 3600 + 600));
    assert.match(res.headers.get("content-type") ?? "", /^text\/html/);
    const page = await res.text();
    assert.ok(page.includes("<h1>Can't open this link</h1><p class=\"lead\">This Receptor account has reached today's limit for file links. Try again in about 5 hours.</p>"), page);
    assert.doesNotMatch(page, /Retry-After/);
  }
});

test("browser file-link errors explain how to recover while non-browser replies stay stable", async () => {
  const { env } = await setUp();
  const crossSite = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}`, { headers: { Origin: "https://other.example", Accept: "text/html" } }), env as never);
  assert.equal(crossSite.status, 403);
  assert.equal(await crossSite.text(), "Open the file link directly in your browser.");
  const invalidPath = `${GATEWAY_ORIGIN}/u/${phoneId}.${"0".repeat(32)}.${TOKEN}`;
  const browser = await worker.fetch(new Request(invalidPath, { headers: { Accept: "text/html" } }), env as never);
  assert.equal(browser.status, 404);
  assert.deepEqual(await readLinkGonePage(browser), LINK_GONE_PAGE);
  const client = await worker.fetch(new Request(invalidPath), env as never);
  assert.equal(client.headers.get("content-type"), "text/plain;charset=UTF-8");
  assert.equal(await client.text(), "Not found");
});

const LINK_GONE_PAGE = { title: "Can't open this link", text: "Ask the person who sent it for a new one." };

async function readLinkGonePage(res: Response): Promise<{ title: string; text: string }> {
  assert.equal(res.headers.get("content-type"), "text/html; charset=utf-8");
  assert.equal(res.headers.get("cache-control"), "no-store");
  assert.equal(res.headers.get("x-content-type-options"), "nosniff");
  const page = await res.text();
  return { title: /<h1>([^<]*)<\/h1>/.exec(page)?.[1] ?? "", text: /<p class="lead">([^<]*)<\/p>/.exec(page)?.[1] ?? "" };
}

test("a link the phone says is gone or missing shows a browser the one page with the phone's status, and anything else gets plain words", async () => {
  for (const [status, words] of [[404, "This link has expired or never existed.\n"], [410, "The shared file is no longer there.\n"]] as const) {
    const phone = new FilePhone((frame) => [{ t: "head", id: frame.id, status, headers: { "content-type": "text/plain; charset=utf-8" } }, { t: "chunk", id: frame.id, data: words }]);
    const { env } = await setUp(phone);
    for (const path of [`/f/${await routed()}/a.txt`, `/u/${await routed()}`]) {
      const browser = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`, { headers: { Accept: "text/html" } }), env as never);
      assert.equal(browser.status, status, path);
      assert.deepEqual(await readLinkGonePage(browser), LINK_GONE_PAGE, path);
      const client = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`), env as never);
      assert.equal(client.status, status, path);
      assert.equal(await client.text(), path.startsWith("/f/") ? words : "This upload link has expired or has been used.\n", path);
    }
  }
});

test("a file link to a phone no account owns shows a browser the link page with 403, and anything else the plain line", async () => {
  const { env, phoneRows, reached } = await setUp();
  phoneRows.rows.delete("owner");
  for (const path of [`/f/${await routed()}/a.txt`, `/u/${await routed()}`]) {
    const browser = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`, { headers: { Accept: "text/html" } }), env as never);
    assert.equal(browser.status, 403, path);
    assert.deepEqual(await readLinkGonePage(browser), LINK_GONE_PAGE, path);
    const client = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`), env as never);
    assert.equal(client.status, 403, path);
    assert.equal(client.headers.get("content-type"), path.startsWith("/f/") ? "text/plain;charset=UTF-8" : "text/plain; charset=utf-8", path);
    assert.equal(client.headers.get("cache-control"), "no-store", path);
    assert.equal(await client.text(), "This phone isn't linked to a Receptor account.\n", path);
  }
  assert.deepEqual(reached, [phoneId, phoneId, phoneId, phoneId]);
});

test("a phone that marks an oversized reply as a retry can't have it read into a browser page", async () => {
  const phone = new FilePhone((frame) => [okHead(frame, "text/plain", { "retry-after": "1" }), { t: "chunk", id: frame.id, data: "x".repeat(PHONE_ANSWER_MAX_BYTES + 1) }]);
  const { env } = await setUp(phone);
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a.txt`, { headers: { Accept: "text/html" } }), env as never);
  assert.deepEqual(await readLinkGonePage(res), { title: "Can't open this link", text: "Try again." });
});
