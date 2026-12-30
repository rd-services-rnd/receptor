import assert from "node:assert/strict";
import { test } from "node:test";
import { markSignInStart, startedInAndroidBrowser } from "../../src/approval/sign-in-start.ts";

const ANDROID = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Mobile Safari/537.36";
const TAPPED = { "Sec-Fetch-Site": "cross-site", "Sec-Fetch-User": "?1", "User-Agent": ANDROID };

function isMarked(headers: Record<string, string>, path = "/authorize?state=a"): boolean {
  return startedInAndroidBrowser(markSignInStart({ headers: new Headers(headers) }, new URL(path, "https://mcp.example")).searchParams);
}

test("a tap on a web page in an Android browser marks the sign-in", () => {
  assert.equal(isMarked(TAPPED), true);
});

test("an app that opens the sign-in itself leaves it unmarked", () => {
  assert.equal(isMarked({ "Sec-Fetch-Site": "cross-site", "User-Agent": ANDROID }), false);
  assert.equal(isMarked({ "Sec-Fetch-Site": "none", "Sec-Fetch-User": "?1", "User-Agent": ANDROID }), false);
});

test("coming back from our own sign-in page adds no mark", () => {
  assert.equal(isMarked({ ...TAPPED, "Sec-Fetch-Site": "same-origin" }), false);
});

test("a computer and an iPhone leave the sign-in unmarked", () => {
  assert.equal(isMarked({ ...TAPPED, "User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Chrome/159.0.0.0 Safari/537.36" }), false);
  assert.equal(isMarked({ ...TAPPED, "User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 26_0 like Mac OS X) Version/26.0 Mobile Safari/604.1" }), false);
});

test("only the sign-in page is marked", () => {
  assert.equal(isMarked(TAPPED, "/settings"), false);
});
