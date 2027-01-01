import assert from "node:assert/strict";
import { test } from "node:test";
import { buildRetryPage, buildRetryReply, PHONE_DISCONNECTED } from "../../src/gateway/retry-reply.ts";

test("a person whose phone disconnects is told to try again, and an agent is told the request may have run", async () => {
  const reply = buildRetryReply(...PHONE_DISCONNECTED);
  assert.equal(await reply.clone().text(), "The phone disconnected before answering. It may already have acted on the request.\n");
  const page = await buildRetryPage(reply, "File link");
  assert.equal(page.status, 503);
  assert.match(await page.text(), /<p class="lead">The phone disconnected\. Try again\.<\/p>/);
});
