import assert from "node:assert/strict";
import { test } from "node:test";
import { toReturnForm } from "../../src/approval/return-form.ts";

test("a web address becomes a form that keeps the address's own fields first", () => {
  assert.deepEqual(toReturnForm("https://claude.ai/api/mcp/auth_callback?tenant=a+b&code=c%2F1&state=s%26t&iss=https%3A%2F%2Fmcp.example"), {
    action: "https://claude.ai/api/mcp/auth_callback",
    fields: [["tenant", "a b"], ["code", "c/1"], ["state", "s&t"], ["iss", "https://mcp.example"]],
  });
});

test("an address on this device stays a link, as no app can claim it", () => {
  for (const address of ["http://localhost:6274/callback", "http://127.0.0.1:33418/", "http://[::1]:33418/cb"]) assert.equal(toReturnForm(`${address}?code=c`), null);
});

test("an app's own kind of address stays a link", () => {
  assert.equal(toReturnForm("cursor://anysphere.cursor-mcp/oauth/callback?code=c"), null);
  assert.equal(toReturnForm("com.example.app:/oauth?code=c"), null);
});

test("a value a form would change stays a link", () => {
  assert.equal(toReturnForm("https://client.example/callback?code=c&state=a%0Ab"), null);
});
