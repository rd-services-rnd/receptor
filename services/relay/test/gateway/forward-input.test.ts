import { test } from "node:test";
import assert from "node:assert/strict";
import { buildWorld, worker } from "../support/gateway-world.ts";
import { readBodyBytes } from "../../src/gateway/forward-input.ts";

const MAX_BODY = 4 * 1024 * 1024;

function toStream(...chunks: Uint8Array[]): ReadableStream<Uint8Array> {
  return new ReadableStream({ start(controller) { for (const chunk of chunks) controller.enqueue(chunk); controller.close(); } });
}

async function input(method: string, length: string | null, size: number): Promise<unknown> {
  let reads = 0;
  const parsed = await readBodyBytes({ method, headers: new Headers(length === null ? {} : { "Content-Length": length }),
    get body() { reads++; return toStream(new Uint8Array(size)); } });
  return parsed === null ? { kind: "too-large", reads } : { kind: "bytes", size: parsed.byteLength, reads };
}

function expectedBody(length: string | null, size: number) {
  if (length === "Infinity" || length === "0x400001" || length === "4194305") return { kind: "too-large", reads: 0 };
  if (size > MAX_BODY) return { kind: "too-large", reads: 1 };
  return { kind: "bytes", size, reads: 1 };
}

test("forward bodies keep numeric coercion, size limits and read order", async () => {
  let cases = 0;
  for (const method of ["POST", "PUT", "DELETE", "get", "OPTIONS"]) {
    for (const length of [null, "", " ", "0", "-1", "+1", "1.5", "NaN", "Infinity", "-Infinity", "0x400001", "4e6", "4194304", "4194305", "bad"]) {
      for (const size of [0, 1, MAX_BODY, MAX_BODY + 1]) {
        const expected = expectedBody(length, size);
        assert.deepEqual(await input(method, length, size), expected, JSON.stringify({ method, length, size }));
        cases++;
      }
    }
  }
  assert.equal(cases, 300);
});

test("forward parsing keeps the exact bytes and propagates body read failures", async () => {
  const headers = new Headers();
  assert.deepEqual(await readBodyBytes({ method: "POST", headers, body: toStream(Uint8Array.from([0, 255]), Uint8Array.from([13, 10])) }), Uint8Array.from([0, 255, 13, 10]));
  assert.deepEqual(await readBodyBytes({ method: "POST", headers, body: null }), new Uint8Array());
  const failure = new Error("body-read");
  const failing = new ReadableStream<Uint8Array>({ pull() { throw failure; } });
  await assert.rejects(readBodyBytes({ method: "POST", headers, body: failing }), (error) => error === failure);
});

function countReadChunks(chunkBytes: number) {
  const counted = { chunks: 0, isCancelled: false };
  const body = new ReadableStream<Uint8Array>({
    pull(controller) { counted.chunks++; controller.enqueue(new Uint8Array(chunkBytes)); },
    cancel() { counted.isCancelled = true; },
  }, { highWaterMark: 0 });
  return { counted, body };
}

test("a body that names no length is read no further than the first bytes over the limit", async () => {
  const { counted, body } = countReadChunks(MAX_BODY / 4);
  assert.deepEqual(await readBodyBytes({ method: "POST", headers: new Headers(), body }), null);
  assert.deepEqual(counted, { chunks: 5, isCancelled: true });
});

test("an enrolment or push token body is refused as unreadable once it passes 8 KB, and is read no further", async () => {
  for (const [method, path] of [["POST", "/v1/enrol"], ["PUT", "/v1/phone/push-token"]]) {
    const { counted, body } = countReadChunks(4096);
    const { env } = await buildWorld();
    const url = `https://${env.CONTROL_LABEL}.${env.ZONE}${path}`;
    const oversized = await worker.fetch(new Request(url, { method, body, duplex: "half" } as RequestInit), env as never);
    const unreadable = await worker.fetch(new Request(url, { method, body: "{" }), env as never);
    assert.deepEqual([oversized.status, await oversized.text()], [unreadable.status, await unreadable.text()], path);
    assert.ok(oversized.status >= 400 && oversized.status < 500, `${path} ${oversized.status}`);
    assert.deepEqual(counted, { chunks: 3, isCancelled: true }, path);
  }
});
