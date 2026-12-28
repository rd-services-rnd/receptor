import { test } from "node:test";
import assert from "node:assert/strict";
import { APPROVAL_REASONS } from "../../src/approval/approval-reason.ts";
import { parsePhoneReply } from "../../src/approval/phone-reply.ts";

const PAGE = { "content-type": "text/html; charset=utf-8" };
const JSON_REPLY = { "content-type": "application/json; charset=UTF-8" };

function parse(status: number, headers: Record<string, string>, text: string | object = "") {
  return parsePhoneReply({ status, headers: new Headers(headers), text: typeof text === "string" ? text : JSON.stringify(text) });
}

function buildPhonePage(number: string, main = "<main class=\"card\">"): string {
  return `<!doctype html><html lang="en-GB"><head><meta charset="utf-8"><meta http-equiv="refresh" content="1;url=/authorize/wait?id=p1_-x">
<title>Approve on your phone · Receptor</title></head><body>${main}<h1>Approve on your phone</h1><p><b>Claude</b> wants to connect.</p><p>Choose this number on your phone.</p><p class="match">${number}</p></main></body></html>`;
}

test("a page from an Android phone or an iPhone gives the pending request and its number", () => {
  for (const main of ["<main class=\"card\">", "<main>"]) {
    assert.deepEqual(parse(200, PAGE, buildPhonePage("57", main)), { kind: "waiting", pending: "p1_-x", matchNumber: "57" });
  }
  assert.deepEqual(parse(200, PAGE, buildPhonePage("&lt;b")), { kind: "waiting", pending: "p1_-x", matchNumber: null });
});

test("JSON and page replies that mean the same thing read the same", () => {
  const location = "https://client.example/callback?code=x";
  assert.deepEqual(parse(200, JSON_REPLY, { status: "waiting", id: "p1_-x", matchNumber: "57" }), parse(200, PAGE, buildPhonePage("57")));
  assert.deepEqual(parse(200, JSON_REPLY, { status: "answered", location }), parse(302, { location }));
  assert.deepEqual(parse(400, JSON_REPLY, { status: "refused" }), parse(400, PAGE, "Can't connect"));
  for (const reason of APPROVAL_REASONS) {
    assert.deepEqual(parse(400, JSON_REPLY, { status: "refused", reason }), { kind: "refused", reason });
    assert.deepEqual(parse(400, { ...PAGE, "x-receptor-refusal": reason }, "Can't connect"), { kind: "refused", reason });
  }
});

test("replies the relay can't use are never read as an approval", () => {
  for (const text of ["", "{", "[]", "null", { status: "approved" }, { status: "answered" }, { status: "waiting" }, { status: "waiting", id: "<b>" }]) {
    assert.equal(parse(200, JSON_REPLY, text).kind, "unreadable", JSON.stringify(text));
  }
  assert.equal(parse(200, PAGE, "<main>Hello</main>").kind, "unreadable");
  assert.equal(parse(302, {}).kind, "unreadable");
  assert.equal(parse(403, PAGE).kind, "unreadable");
  assert.equal(parse(503, PAGE).kind, "unreachable");
  assert.deepEqual(parse(429, PAGE), { kind: "refused", reason: "over_limit" });
});
