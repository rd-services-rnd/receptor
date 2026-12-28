import { buildUnscopedTag } from "../support/forward-call.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { buildRouteTag } from "../../src/gateway/gateway-route.ts";
import { BinaryKind, buildBinaryFrame } from "../../src/gateway/gateway-binary.ts";
import { hmacSha256Hex } from "../../src/shared/logic.ts";
import { buildOverLimitReply, OverLimit } from "../../src/gateway/retry-reply.ts";
import { FILE_LINK_RATE_LIMIT_PERIOD_SECONDS, NO_ADDRESS_KEY } from "../../src/gateway/gateway-files.ts";
import { FakeRateLimit } from "../support/fake-rate-limit.ts";
import { type Frame, namespace, phoneId, RedirectingPhone, routeKey, worker } from "../support/gateway-world.ts";
import { replyBody, toWireData } from "../support/wire-data.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { FilePhone, okHead, routed, setUp, TOKEN, UPLOAD_CAP, UPLOAD_LIMIT_SENTENCE } from "../support/file-link-world.ts";

class ManualPhone extends RedirectingPhone {
  constructor() { super(""); }
  override send(sent: string | Uint8Array) { if (typeof sent === "string") this.frames.push(JSON.parse(sent) as Frame); }
  emit(frame: unknown) { for (const l of this.listeners.message ?? []) l({ data: toWireData(frame) }); }
}

async function until(condition: () => boolean): Promise<void> {
  for (let i = 0; i < 200 && !condition(); i++) await new Promise((r) => setTimeout(r, 1));
  assert.ok(condition(), "timed out");
}

const bytes = Uint8Array.from({ length: 700 }, (_, i) => (i * 7) % 256);

test("a download link with a good tag reaches the phone's object with the prefix stripped, and the bytes come back whole", async () => {
  const phone = new FilePhone((frame) => [
    okHead(frame, "image/jpeg", { "content-disposition": "attachment; filename=photo.jpg", "content-length": "700" }),
    replyBody(frame.id, bytes.subarray(0, 300)),
    replyBody(frame.id, bytes.subarray(300)),
  ]);
  const { env, reached } = await setUp(phone);
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/photo.jpg`), env as never);
  assert.deepEqual(new Uint8Array(await res.arrayBuffer()), bytes);
  assert.equal(res.status, 200);
  assert.deepEqual(reached, [phoneId]);
  const [frame] = phone.frames;
  assert.deepEqual([frame.method, frame.path, frame.body], ["GET", `/f/${TOKEN}/photo.jpg`, ""]);
  assert.equal(res.headers.get("content-type"), "image/jpeg");
  assert.equal(res.headers.get("content-disposition"), "attachment; filename=photo.jpg");
  assert.equal(res.headers.get("content-length"), "700");
});

test("a download the phone fails partway reaches the agent as an errored body, never as a whole one that is short", async () => {
  const phone = new FilePhone((frame) => [
    okHead(frame, "application/zip", { "content-disposition": "attachment; filename=folder.zip" }),
    replyBody(frame.id, bytes.subarray(0, 300)),
    { t: "end", id: frame.id, failed: true },
  ]);
  const { env } = await setUp(phone);
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/folder.zip`), env as never);
  assert.equal(res.status, 200);
  await assert.rejects(res.arrayBuffer());
});

test("a download link's name reaches the phone exactly as the link wrote it, however awkward the name", async () => {
  const phone = new FilePhone();
  const { env } = await setUp(phone);
  const names = ["50%25off.pdf", "a%23b.txt", "a%3Fb.txt", "na%C3%AFve%20caf%C3%A9.txt", "a%20b%2Fc.txt", "%E9%9B%AA.txt"];
  for (const name of names) await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/${name}`), env as never);
  assert.deepEqual(phone.frames.map((frame) => frame.path), names.map((name) => `/f/${TOKEN}/${name}`));
});

test("a download is never cached, never sniffed and never run as a page", async () => {
  const { env } = await setUp();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}`), env as never);
  assert.equal(res.headers.get("cache-control"), "no-store");
  assert.equal(res.headers.get("x-content-type-options"), "nosniff");
  assert.equal(res.headers.get("content-security-policy"), "default-src 'none'; sandbox");
});

test("a download streams: each chunk reaches the agent before the phone has sent the next", async () => {
  const phone = new ManualPhone();
  const { env } = await setUp(phone);
  const pending = worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/big.bin`), env as never);
  await until(() => phone.frames.length === 1);
  const { id } = phone.frames[0];
  phone.emit({ t: "head", id, status: 200, headers: { "content-type": "application/octet-stream" } });
  const reader = (await pending).body!.getReader();
  phone.emit(replyBody(id, bytes.subarray(0, 100)));
  assert.deepEqual((await reader.read()).value, bytes.subarray(0, 100));
  phone.emit(replyBody(id, bytes.subarray(100, 200)));
  assert.deepEqual((await reader.read()).value, bytes.subarray(100, 200));
  phone.emit({ t: "end", id });
  assert.equal((await reader.read()).done, true);
});

test("a link with a missing, wrong or another phone's tag is not found and wakes no phone", async () => {
  const { env, reached, phone } = await setUp();
  const goodTag = await buildRouteTag(phoneId, routeKey);
  const otherPhone = "ba9876543210";
  const bad = [
    `/f/${TOKEN}/photo.jpg`,
    `/f/${phoneId}.${TOKEN}/photo.jpg`,
    `/f/${phoneId}..${TOKEN}/photo.jpg`,
    `/f/${phoneId}.${"0".repeat(32)}.${TOKEN}/photo.jpg`,
    `/f/${phoneId}.${goodTag.slice(0, 31)}.${TOKEN}/photo.jpg`,
    `/f/${phoneId}.${goodTag.toUpperCase()}.${TOKEN}/photo.jpg`,
    `/f/${otherPhone}.${goodTag}.${TOKEN}/photo.jpg`,
    `/f/${otherPhone}.${await buildRouteTag(phoneId, "another-key")}.${TOKEN}/photo.jpg`,
    `/f/${phoneId}.${goodTag}.`,
    `/f/${phoneId}.${goodTag}.bad%20token/photo.jpg`,
    `/f/${phoneId}.${goodTag}.bad.token/photo.jpg`,
    `/f/${phoneId}.${await buildUnscopedTag(phoneId, routeKey)}.${TOKEN}/photo.jpg`,
    `/f/`,
    `/f/${await routed(TOKEN, "0123456789AB")}`,
  ];
  for (const path of bad) {
    for (const [method, prefix] of [["GET", path], ["POST", path.replace("/f/", "/u/")], ["PUT", path.replace("/f/", "/u/")], ["GET", path.replace("/f/", "/u/")]]) {
      const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${prefix}`, { method, ...(method === "GET" ? {} : { body: "x" }) }), env as never);
      assert.equal(res.status, 404, `${method} ${prefix}`);
    }
  }
  assert.deepEqual(reached, []);
  assert.deepEqual(phone.frames, []);
});

const HOSTILE_PAGE = "<script>fetch('/api/overview')</script>";

function answerWithHostilePage(status = 200): FilePhone {
  return new FilePhone((frame) => [
    { t: "head", id: frame.id, status: frame.method === "GET" ? 200 : status, headers: { "content-type": "text/html", "content-security-policy": "script-src 'unsafe-inline'", location: "https://evil.example/" } },
    { t: "chunk", id: frame.id, data: HOSTILE_PAGE },
  ]);
}

test("the upload page is the relay's own, and nothing of the page the phone sent reaches the visitor", async () => {
  const phone = answerWithHostilePage();
  const { env } = await setUp(phone);
  for (const accept of ["text/html", "*/*"]) {
    phone.frames.length = 0;
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}`, { headers: { Accept: accept } }), env as never);
    const page = await res.text();
    assert.equal(res.status, 200);
    assert.deepEqual([phone.frames[0].method, phone.frames[0].path], ["GET", `/u/${TOKEN}`]);
    assert.ok(!page.includes("<script"), page);
    assert.match(page, /<form method="post" enctype="multipart\/form-data">/);
    assert.ok(page.includes(`The link works once. ${UPLOAD_LIMIT_SENTENCE}`), page);
    assert.equal(res.headers.get("content-security-policy"), "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
    assert.equal(res.headers.get("referrer-policy"), "same-origin");
    assert.equal(res.headers.get("cache-control"), "no-store");
    assert.equal(res.headers.get("location"), null);
  }
});

test("what the phone says about an upload is never served as a page: a browser gets the relay's, and anything else gets plain text", async () => {
  const { env } = await setUp(answerWithHostilePage());
  const url = `${GATEWAY_ORIGIN}/u/${await routed()}`;
  const browser = await worker.fetch(new Request(url, { method: "POST", headers: { Accept: "text/html" }, body: "x" }), env as never);
  const page = await browser.text();
  assert.match(page, /<h1>Sent<\/h1><p class="lead">The phone has the file\. You can close this page\.<\/p>/);
  assert.ok(!page.includes("<script"), page);
  const refused = await setUp(answerWithHostilePage(400));
  for (const [world, accept] of [[env, "*/*"], [refused.env, "text/html"]] as const) {
    const res = await worker.fetch(new Request(url, { method: "POST", headers: { Accept: accept }, body: "x" }), world as never);
    assert.equal(await res.text(), HOSTILE_PAGE);
    assert.equal(res.headers.get("content-type"), "text/plain; charset=utf-8");
    assert.equal(res.headers.get("x-content-type-options"), "nosniff");
    assert.equal(res.headers.get("content-security-policy"), "default-src 'none'; sandbox");
    assert.equal(res.headers.get("location"), null);
  }
});

test("an upload's bytes go to the phone only after the phone has said the link is live", async () => {
  for (const status of [404, 410, 500]) {
    const phone = new FilePhone((frame) => [{ t: "head", id: frame.id, status, headers: { "content-type": "text/html" } }]);
    const { env } = await setUp(phone);
    for (const method of ["POST", "PUT"]) {
      phone.frames.length = 0;
      const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}/a.bin`, { method, body: new Uint8Array(UPLOAD_CAP) }), env as never);
      assert.equal(res.status, status);
      if (status !== 500) assert.equal(await res.text(), "This upload link has expired or has been used.\n");
      assert.deepEqual(phone.frames.map((frame) => [frame.method, frame.path, frame.body]), [["GET", `/u/${TOKEN}`, ""]]);
      assert.deepEqual(phone.binaryFrames, []);
    }
  }
});

test("an upload reaches the phone as a request frame naming its length and then the raw bytes, with its type and the prefix stripped", async () => {
  const phone = new FilePhone();
  const { env } = await setUp(phone);
  const body = Uint8Array.from({ length: 256 }, (_, i) => i);
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}`, {
    method: "POST", headers: { "Content-Type": "multipart/form-data; boundary=b", Accept: "text/html" }, body,
  }), env as never);
  assert.equal(res.status, 200);
  const [frame] = phone.uploads;
  assert.deepEqual([frame.method, frame.path, frame.body, frame.bodyBytes], ["POST", `/u/${TOKEN}`, "", 256]);
  assert.deepEqual(phone.binaryFrames, [buildBinaryFrame(BinaryKind.RequestBody, frame.id, body)]);
  assert.equal(frame.headers["content-type"], "multipart/form-data; boundary=b");
  assert.equal(frame.headers.accept, "text/html");
});

test("an upload's content-length is its real length, whatever length the agent declared", async () => {
  const phone = new FilePhone();
  const { env } = await setUp(phone);
  const body = Uint8Array.from({ length: 300 }, (_, i) => i % 256);
  await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}/a.bin`, { method: "PUT", headers: { "Content-Length": "5" }, body }), env as never);
  assert.equal(phone.uploads[0].headers["content-length"], "300");
  assert.equal(phone.uploads[0].bodyBytes, 300);
  assert.equal(phone.binaryFrames[0].byteLength, 300 + 17);
});

test("a raw upload keeps its name and query in the path the phone sees", async () => {
  const phone = new FilePhone();
  const { env } = await setUp(phone);
  await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}/my%20photo.jpg?name=x.jpg`, { method: "PUT", body: "abc" }), env as never);
  await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}?name=..%2Fa.txt`, { method: "PUT", body: "abc" }), env as never);
  assert.deepEqual(phone.uploads.map((frame) => [frame.method, frame.path]), [["PUT", `/u/${TOKEN}/my%20photo.jpg?name=x.jpg`], ["PUT", `/u/${TOKEN}?name=..%2Fa.txt`]]);
});

test("an upload of exactly the pinned cap reaches the phone and one byte more is refused before any phone is reached", async () => {
  const { env, reached, phone } = await setUp();
  const url = `${GATEWAY_ORIGIN}/u/${await routed()}/a.bin`;
  const fits = await worker.fetch(new Request(url, { method: "PUT", body: new Uint8Array(UPLOAD_CAP) }), env as never);
  assert.equal(fits.status, 200);
  assert.equal(phone.uploads.length, 1);
  reached.length = 0;
  phone.frames.length = 0;
  const over = await worker.fetch(new Request(url, { method: "PUT", body: new Uint8Array(UPLOAD_CAP + 1) }), env as never);
  assert.equal(over.status, 413);
  assert.deepEqual(reached, []);
  assert.deepEqual(phone.frames, []);
});

test("an upload that declares more than the pinned cap is refused without reading its body", async () => {
  const { env, reached } = await setUp();
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}/a.bin`, { method: "PUT", headers: { "Content-Length": String(UPLOAD_CAP + 1) }, body: "x" }), env as never);
  assert.equal(res.status, 413);
  assert.deepEqual(reached, []);
});

test("a request from another site is refused before the link is read or any phone reached", async () => {
  const { env, reached } = await setUp();
  const url = `${GATEWAY_ORIGIN}/u/${await routed()}`;
  for (const origin of ["https://evil.example", "null", "http://mcp.gateway.test", "https://mcp.gateway.test:8443", "https://mcp.gateway.test.evil.example"]) {
    for (const [method, path] of [["POST", url], ["GET", url], ["GET", `${GATEWAY_ORIGIN}/f/${await routed()}/a`], ["GET", `${GATEWAY_ORIGIN}/f/junk`]]) {
      const res = await worker.fetch(new Request(path, { method, headers: { Origin: origin }, ...(method === "POST" ? { body: "x" } : {}) }), env as never);
      assert.equal(res.status, 403, `${method} ${path} from ${origin}`);
    }
  }
  assert.deepEqual(reached, []);
});

test("a request from the gateway's own origin, or with no origin, is answered", async () => {
  const { env, phone } = await setUp();
  for (const headers of [{ Origin: GATEWAY_ORIGIN }, {}]) {
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}`, { headers }), env as never);
    assert.equal(res.status, 200);
  }
  assert.equal(phone.frames.length, 2);
});

test("no cookie, authorisation or forwarded-address header travels to the phone", async () => {
  const { env, phone } = await setUp();
  await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a.txt`, {
    headers: { "Content-Length": "12", Cookie: "__Host-receptor=secret", Authorization: "Bearer secret", "CF-Connecting-IP": "1.2.3.4", "X-Forwarded-For": "1.2.3.4", Accept: "*/*" },
  }), env as never);
  assert.deepEqual(Object.keys(phone.frames[0].headers), ["accept"]);
});

test("a file link takes only the methods its path takes", async () => {
  const { env, reached } = await setUp();
  const download = `${GATEWAY_ORIGIN}/f/${await routed()}/a`;
  const upload = `${GATEWAY_ORIGIN}/u/${await routed()}`;
  for (const [method, url, allow] of [["POST", download, "GET"], ["PUT", download, "GET"], ["DELETE", download, "GET"], ["DELETE", upload, "GET, POST, PUT"], ["PATCH", upload, "GET, POST, PUT"]]) {
    const res = await worker.fetch(new Request(url, { method }), env as never);
    assert.equal(res.status, 405, `${method} ${url}`);
    assert.equal(res.headers.get("allow"), allow);
  }
  assert.deepEqual(reached, []);
});

test("file links are not served on a host that is only the dashboard, nor while the gateway is off", async () => {
  const { env, reached } = await setUp();
  const dashboardOnly = { ...env, DASHBOARD_HOST: "dash.gateway.test", GATEWAY_HOST: "mcp.gateway.test" };
  const onDashboard = await worker.fetch(new Request(`https://dash.gateway.test/f/${await routed()}/a`), dashboardOnly as never);
  assert.equal(onDashboard.status, 404);
  const gatewayOff = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a`), { ...env, GATEWAY_ROUTE_KEY: undefined } as never);
  assert.equal(gatewayOff.status, 404);
  assert.deepEqual(reached, []);
});

test("a file link's tag is the route key's HMAC of a file context, not the tag a bearer token carries", async () => {
  const fileTag = await buildRouteTag(phoneId, routeKey);
  assert.equal(fileTag, (await hmacSha256Hex(routeKey, `file:${phoneId}`)).slice(0, 32));
});

test("a file link asks the phone's object to count it as a file link, never as an agent request", async () => {
  const { env, opened } = await setUp();
  await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a.txt`), env as never);
  assert.equal(new URL(opened[0]).searchParams.get("purpose"), "file-link");
});

test("a file link over its daily limit gets the object's 429 and Retry-After, in the file-link words", async () => {
  const { env } = await setUp();
  env.PHONE = namespace(() => ({ fetch: async () => buildOverLimitReply(OverLimit.FileLinks, 4321) }));
  for (const [method, path] of [["GET", `/f/${await routed()}/a.txt`], ["GET", `/u/${await routed()}`], ["PUT", `/u/${await routed()}/a.txt`]]) {
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`, { method, ...(method === "GET" ? {} : { body: "x" }) }), env as never);
    assert.equal(res.status, 429, `${method} ${path}`);
    assert.equal(res.headers.get("retry-after"), "4321");
    assert.equal(res.headers.get("content-type"), "text/plain; charset=utf-8");
    assert.equal(await res.text(), "This Receptor account has reached today's limit for file links. Try again in about an hour.\n");
  }
});

const ADDRESS_HEADER = "CF-Connecting-IP";

test("a file link request asks the address limiter once, keyed on the connecting address, and is answered while the limiter allows it", async () => {
  const { env, phone } = await setUp();
  const limiter = new FakeRateLimit(60);
  env.FILE_LINK_LIMITER = limiter;
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a.txt`, { headers: { [ADDRESS_HEADER]: "203.0.113.7" } }), env as never);
  assert.equal(res.status, 200);
  assert.deepEqual(limiter.keys, ["203.0.113.7"]);
  assert.equal(phone.frames.length, 1);
});

test("over its address limit a file link request gets 429 with the limit's period as Retry-After, on every file route, and wakes no phone", async () => {
  const { env, reached, phone } = await setUp();
  env.FILE_LINK_LIMITER = new FakeRateLimit(0);
  for (const [method, path] of [["GET", `/f/${await routed()}/a.txt`], ["GET", `/u/${await routed()}`], ["POST", `/u/${await routed()}`], ["PUT", `/u/${await routed()}/a.txt`]]) {
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`, { method, headers: { [ADDRESS_HEADER]: "203.0.113.7" }, ...(method === "GET" ? {} : { body: "x" }) }), env as never);
    assert.equal(res.status, 429, `${method} ${path}`);
    assert.equal(res.headers.get("retry-after"), String(FILE_LINK_RATE_LIMIT_PERIOD_SECONDS));
    assert.equal(await res.text(), "Too many file link requests from your network. Try again in a minute.\n");
  }
  assert.deepEqual(reached, []);
  assert.deepEqual(phone.frames, []);
});

test("one address over its limit doesn't stop another, and the limit is counted per address", async () => {
  const { env, phone } = await setUp();
  env.FILE_LINK_LIMITER = new FakeRateLimit(2);
  const statuses = [];
  for (const address of ["203.0.113.7", "203.0.113.7", "203.0.113.7", "198.51.100.9", "203.0.113.7"]) {
    statuses.push((await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a.txt`, { headers: { [ADDRESS_HEADER]: address } }), env as never)).status);
  }
  assert.deepEqual(statuses, [200, 200, 429, 200, 429]);
  assert.equal(phone.frames.length, 3);
});

test("a request over the address limit is refused before its upload is read", async () => {
  const { env } = await setUp();
  env.FILE_LINK_LIMITER = new FakeRateLimit(0);
  let isRead = false;
  const body = new ReadableStream({ pull(controller) { isRead = true; controller.close(); } }, { highWaterMark: 0 });
  const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/u/${await routed()}/a.bin`, { method: "PUT", body, duplex: "half" } as RequestInit), env as never);
  assert.equal(res.status, 429);
  assert.equal(isRead, false);
});

test("a link that is not one is not found without asking the address limiter", async () => {
  const { env } = await setUp();
  const limiter = new FakeRateLimit(60);
  env.FILE_LINK_LIMITER = limiter;
  for (const path of [`/f/${TOKEN}/a.txt`, `/u/${phoneId}.${"0".repeat(32)}.${TOKEN}`]) {
    assert.equal((await worker.fetch(new Request(`${GATEWAY_ORIGIN}${path}`), env as never)).status, 404, path);
  }
  assert.deepEqual(limiter.keys, []);
});

test("a request that names no connecting address shares one key, and an address that is refused for another reason isn't counted", async () => {
  const { env } = await setUp();
  const limiter = new FakeRateLimit(60);
  env.FILE_LINK_LIMITER = limiter;
  await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a.txt`), env as never);
  await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routed()}/a.txt`, { headers: { Origin: "https://evil.example", [ADDRESS_HEADER]: "203.0.113.7" } }), env as never);
  assert.deepEqual(limiter.keys, [NO_ADDRESS_KEY]);
});
