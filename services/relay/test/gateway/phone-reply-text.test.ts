import { test } from "node:test";
import assert from "node:assert/strict";
import { readPhoneReplyText } from "../../src/gateway/phone-reply-text.ts";

const LIMIT_BYTES = 100;

test("a reply up to the limit is read whole", async () => {
  assert.equal(await readPhoneReplyText(new Response("é".repeat(LIMIT_BYTES / 2)), LIMIT_BYTES), "é".repeat(LIMIT_BYTES / 2));
  assert.equal(await readPhoneReplyText(new Response(null), LIMIT_BYTES), "");
});

test("an endless reply is cancelled as failed once it passes the limit", async () => {
  let sentBytes = 0;
  let cancelledWith: unknown = null;
  const endless = new ReadableStream<Uint8Array>({
    pull(controller) { controller.enqueue(new Uint8Array(10)); sentBytes += 10; },
    cancel(reason) { cancelledWith = reason; },
  });
  assert.equal(await readPhoneReplyText(new Response(endless), LIMIT_BYTES), null);
  assert.equal(cancelledWith, "failed");
  assert.ok(sentBytes <= LIMIT_BYTES + 30, String(sentBytes));
});
