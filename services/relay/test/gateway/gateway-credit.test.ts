import { test } from "node:test";
import assert from "node:assert/strict";
import { relayReplyWithRefusal } from "../../src/gateway/gateway-forward.ts";
import { GatewayClose, REPLY_WINDOW_BYTES } from "../../src/gateway/gateway-frame.ts";
import { replyBody } from "../support/wire-data.ts";
import { FakeGatewaySocket } from "../support/fake-gateway-socket.ts";

const id = "0123456789abcdef0123456789abcdef";
const FRAME_BYTES = 256 * 1024;
const BATCH_BYTES = REPLY_WINDOW_BYTES / 4;
const timings = { replyTimeoutMs: 60_000, keepAliveMs: 60_000 };

interface CreditFrame { t: "credit"; id: string; bytes: number }

class CreditSocket extends FakeGatewaySocket {
  credits: CreditFrame[] = [];
  onCredit: (bytes: number) => void = () => {};
  send(frame: string | Uint8Array) {
    if (typeof frame !== "string") return;
    const sent = JSON.parse(frame) as { t: string };
    if (sent.t !== "credit") return;
    this.credits.push(sent as CreditFrame);
    queueMicrotask(() => this.onCredit((sent as CreditFrame).bytes));
  }
}

class PacedPhone {
  allowanceBytes = REPLY_WINDOW_BYTES;
  sentBytes = 0;
  isEnded = false;

  constructor(
    private readonly ws: CreditSocket,
    private readonly totalBytes: number,
    private readonly isText = false,
    private readonly contentType = "application/octet-stream",
  ) {
    ws.onCredit = (bytes) => { this.allowanceBytes += bytes; this.pump(); };
  }

  start(): void {
    this.ws.frame({ t: "head", id, status: 200, headers: { "content-type": this.contentType } });
    this.pump();
  }

  private pump(): void {
    while (this.allowanceBytes > 0 && this.sentBytes < this.totalBytes) {
      const bytes = Math.min(FRAME_BYTES, this.totalBytes - this.sentBytes);
      this.ws.frame(this.isText ? { t: "chunk", id, data: "é".repeat(bytes / 2) } : replyBody(id, patternAt(this.sentBytes, bytes)));
      this.allowanceBytes -= bytes;
      this.sentBytes += bytes;
    }
    if (this.sentBytes === this.totalBytes && !this.isEnded) {
      this.isEnded = true;
      this.ws.frame({ t: "end", id });
    }
  }
}

function patternAt(offset: number, length: number): Uint8Array {
  return Uint8Array.from({ length }, (_, i) => (offset + i) % 251);
}

const nextTurn = () => new Promise<void>((resolve) => setImmediate(resolve));

async function readWithin(reader: ReadableStreamDefaultReader<Uint8Array>, ms = 5_000) {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const stalled = new Promise<never>((_, reject) => { timer = setTimeout(() => reject(new Error("the reader stalled: no credit came")), ms); });
  try { return await Promise.race([reader.read(), stalled]); } finally { clearTimeout(timer); }
}

async function start(totalBytes: number, isText = false, contentType?: string) {
  const ws = new CreditSocket();
  const pending = relayReplyWithRefusal(ws, [JSON.stringify({ t: "req", id })], timings).then(reply => reply.res);
  const phone = new PacedPhone(ws, totalBytes, isText, contentType);
  phone.start();
  const res = await pending;
  return { ws, phone, res, reader: res.body!.getReader() };
}

test("a reader that is slower than the phone keeps the bytes the Worker holds to the window plus one frame, and the download still arrives whole", async () => {
  const total = 8 * 1024 * 1024;
  const { phone, reader } = await start(total);
  let readBytes = 0;
  let mostHeldBytes = 0;
  for (;;) {
    mostHeldBytes = Math.max(mostHeldBytes, phone.sentBytes - readBytes);
    const { done, value } = await readWithin(reader);
    if (done) break;
    assert.equal(value[0], readBytes % 251);
    assert.equal(value[value.length - 1], (readBytes + value.length - 1) % 251);
    readBytes += value.length;
    await nextTurn();
  }
  assert.equal(readBytes, total);
  assert.ok(mostHeldBytes <= REPLY_WINDOW_BYTES + FRAME_BYTES, `held ${mostHeldBytes} bytes`);
  assert.ok(mostHeldBytes >= REPLY_WINDOW_BYTES, `held only ${mostHeldBytes} bytes, so the window is not used`);
});

test("a reader that never reads gets no credit past the first window, which the phone may use without asking", async () => {
  const { ws, phone, reader } = await start(8 * 1024 * 1024);
  await nextTurn();
  await nextTurn();
  assert.equal(phone.sentBytes, REPLY_WINDOW_BYTES);
  assert.deepEqual(ws.credits, []);
  await reader.cancel();
});

test("a phone that sends more than a window past its credit has its request ended, and the Worker keeps no more of the reply", async () => {
  const ws = new CreditSocket();
  const pending = relayReplyWithRefusal(ws, [], timings).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: { "content-type": "application/octet-stream" } });
  const res = await pending;
  const frame = new Uint8Array(FRAME_BYTES);
  for (let sent = 0; sent < 2 * REPLY_WINDOW_BYTES; sent += FRAME_BYTES) ws.frame(replyBody(id, frame));
  assert.deepEqual(ws.closed, []);
  ws.frame(replyBody(id, frame));
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "failed"]]);
  await assert.rejects(res.arrayBuffer(), /gateway reply failed/);
});

test("credit is granted as the reader reads, in batches of a quarter of a window or more, never more than a window at once, and never beyond the bytes read", async () => {
  const total = 6 * 1024 * 1024;
  const { ws, reader } = await start(total);
  let readBytes = 0;
  for (;;) {
    const { done, value } = await readWithin(reader);
    if (done) break;
    readBytes += value.length;
    const credited = ws.credits.reduce((sum, credit) => sum + credit.bytes, 0);
    assert.ok(credited <= readBytes, `credited ${credited} after reading ${readBytes}`);
    await nextTurn();
  }
  assert.ok(ws.credits.length > 0);
  for (const credit of ws.credits) {
    assert.equal(credit.id, id);
    assert.ok(credit.bytes >= BATCH_BYTES && credit.bytes <= REPLY_WINDOW_BYTES, `a credit of ${credit.bytes}`);
  }
});

test("a text reply is paced by its UTF-8 bytes, not by its characters", async () => {
  const total = 4 * 1024 * 1024;
  const { phone, reader } = await start(total, true, "text/event-stream");
  const decoder = new TextDecoder();
  let readBytes = 0;
  let mostHeldBytes = 0;
  for (;;) {
    mostHeldBytes = Math.max(mostHeldBytes, phone.sentBytes - readBytes);
    const { done, value } = await readWithin(reader);
    if (done) break;
    assert.match(decoder.decode(value), /^é+$/);
    readBytes += value.length;
    await nextTurn();
  }
  assert.equal(readBytes, total);
  assert.ok(mostHeldBytes <= REPLY_WINDOW_BYTES + FRAME_BYTES, `held ${mostHeldBytes} bytes`);
});

test("a reply that fits in the first window needs no credit at all", async () => {
  const { ws, reader } = await start(REPLY_WINDOW_BYTES - FRAME_BYTES / 2);
  let readBytes = 0;
  for (;;) {
    const { done, value } = await readWithin(reader);
    if (done) break;
    readBytes += value.length;
  }
  assert.equal(readBytes, REPLY_WINDOW_BYTES - FRAME_BYTES / 2);
  assert.deepEqual(ws.credits, []);
});

test("a reader that goes away is the end of the credit, and the phone's frames after that are not read", async () => {
  const { ws, phone, reader } = await start(8 * 1024 * 1024);
  await readWithin(reader);
  await nextTurn();
  await reader.cancel();
  const creditsAtCancel = ws.credits.length;
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "caller-left"]]);
  ws.onCredit(REPLY_WINDOW_BYTES);
  await nextTurn();
  assert.equal(ws.credits.length, creditsAtCancel);
});

for (const status of [204, 205, 304]) {
  test(`a ${status} reply has no body and reports the read when the phone ends it`, async () => {
    const ws = new CreditSocket();
    const reports: (boolean | null)[] = [];
    const pending = relayReplyWithRefusal(ws, [], timings, undefined, async (read) => { reports.push(read); });
    try {
      ws.frame({ t: "head", id, status, headers: { "content-type": "text/plain" } });
      const { res } = await pending;
      assert.equal(res.status, status);
      assert.equal(res.body, null);
      assert.equal(res.headers.get("content-type"), "text/plain");
      assert.deepEqual(ws.closed, []);
      assert.deepEqual(reports, []);
    } finally {
      ws.frame({ t: "end", id, readUntrusted: true });
    }
    assert.deepEqual(ws.closed, [[GatewayClose.Normal, "end"]]);
    assert.deepEqual(reports, [true]);
  });
}

test("an invalid response header closes the socket and returns the offline reply", async () => {
  const ws = new CreditSocket();
  const pending = relayReplyWithRefusal(ws, [], { ...timings, replyTimeoutMs: 500 }).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: { "content-type": "text/plain\r\ninvalid" } });
  assert.equal((await pending).status, 503);
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "failed"]]);
});

test("failed credit delivery closes the socket and errors the reader immediately", async () => {
  const { ws, reader } = await start(REPLY_WINDOW_BYTES + FRAME_BYTES);
  let attempts = 0;
  ws.send = () => { attempts++; throw new Error("socket closed"); };
  try {
    for (let read = 0; read < BATCH_BYTES; read += FRAME_BYTES) await readWithin(reader);
    await nextTurn();
    assert.equal(attempts, 1);
    assert.deepEqual(ws.closed, [[GatewayClose.Normal, "closed"]]);
    await assert.rejects(reader.closed, /gateway reply closed/);
  } finally {
    if (!ws.closed.length) await reader.cancel();
  }
});
