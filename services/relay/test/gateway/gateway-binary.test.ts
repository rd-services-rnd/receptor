import { test } from "node:test";
import assert from "node:assert/strict";
import { relayReplyWithRefusal } from "../../src/gateway/gateway-forward.ts";
import { BINARY_HEADER_BYTES, BinaryKind, buildBinaryFrame, parseBinaryFrame } from "../../src/gateway/gateway-binary.ts";
import { BODY_BYTES_FIELD, buildRequestFrames, GATEWAY_FRAME_MAX_BYTES, GatewayClose, parseGatewayReply, parseRequestFrameFor } from "../../src/gateway/gateway-frame.ts";
import { toWireData } from "../support/wire-data.ts";
import { FakeGatewaySocket } from "../support/fake-gateway-socket.ts";

const id = "0123456789abcdef0123456789abcdef";
const timings = { replyTimeoutMs: 60_000, keepAliveMs: 60_000 };
const bytes = Uint8Array.from({ length: 700 }, (_, i) => (i * 7) % 256);
const toBuffer = (frame: Uint8Array) => toWireData(frame) as ArrayBuffer;

test("the Worker asks its socket for binary messages as array buffers, which workerd otherwise hands over as blobs", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  assert.equal(ws.binaryType, "arraybuffer");
  ws.frame({ t: "head", id, status: 200, headers: {} });
  const res = await pending;
  ws.frame({ t: "end", id });
  await res.text();
});

test("a binary frame is the kind byte, the sixteen bytes of the request id and then the payload", () => {
  const frame = buildBinaryFrame(BinaryKind.ReplyBody, id, bytes);
  assert.equal(frame.byteLength, BINARY_HEADER_BYTES + bytes.byteLength);
  assert.deepEqual([...frame.subarray(0, BINARY_HEADER_BYTES)], [2, 0x01, 0x23, 0x45, 0x67, 0x89, 0xab, 0xcd, 0xef, 0x01, 0x23, 0x45, 0x67, 0x89, 0xab, 0xcd, 0xef]);
  assert.deepEqual([...frame.subarray(BINARY_HEADER_BYTES)], [...bytes]);
  const parsed = parseBinaryFrame(toBuffer(frame));
  assert.deepEqual(parsed && { kind: parsed.kind, id: parsed.id, payload: [...parsed.payload] }, { kind: BinaryKind.ReplyBody, id, payload: [...bytes] });
});

test("a binary frame with no full header, or a kind nobody speaks, is not read", () => {
  const whole = buildBinaryFrame(BinaryKind.RequestBody, id, bytes);
  assert.equal(parseBinaryFrame(new ArrayBuffer(0)), null);
  assert.equal(parseBinaryFrame(toBuffer(whole.subarray(0, BINARY_HEADER_BYTES - 1))), null);
  for (const kind of [0, 3, 255]) assert.equal(parseBinaryFrame(toBuffer(Uint8Array.from([kind, ...whole.subarray(1)]))), null, `kind ${kind}`);
  assert.deepEqual(parseBinaryFrame(toBuffer(whole.subarray(0, BINARY_HEADER_BYTES)))?.payload.byteLength, 0);
});

test("binary reply bytes reach the agent exactly, however they were cut into frames", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: { "content-type": "application/octet-stream" } });
  const res = await pending;
  ws.frame(buildBinaryFrame(BinaryKind.ReplyBody, id, bytes.subarray(0, 300)));
  ws.frame(buildBinaryFrame(BinaryKind.ReplyBody, id, bytes.subarray(300)));
  ws.frame({ t: "end", id });
  assert.deepEqual(new Uint8Array(await res.arrayBuffer()), bytes);
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "end"]]);
});

test("a text chunk is still text, and text and binary chunks can follow one another", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: { "content-type": "text/plain" } });
  const res = await pending;
  ws.frame({ t: "chunk", id, data: "AQID " });
  ws.frame(buildBinaryFrame(BinaryKind.ReplyBody, id, new TextEncoder().encode("and bytes")));
  ws.frame({ t: "end", id });
  assert.equal(await res.text(), "AQID and bytes");
});

test("an end that says the reply failed errors the body after the bytes already sent, where a whole end closes it", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: { "content-length": "700" } });
  const res = await pending;
  const reader = res.body!.getReader();
  ws.frame(buildBinaryFrame(BinaryKind.ReplyBody, id, bytes.subarray(0, 300)));
  assert.deepEqual((await reader.read()).value, bytes.subarray(0, 300));
  ws.frame({ t: "end", id, failed: true });
  await assert.rejects(reader.read());
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "failed"]]);
});

test("a failed end before any head is a 503 the agent can retry, not a reply", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  ws.frame({ t: "end", id, failed: true });
  const res = await pending;
  assert.equal(res.status, 503);
  assert.equal(res.headers.get("retry-after"), "5");
});

test("a binary frame that is not a reply body is ignored and the reply carries on", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: {} });
  const res = await pending;
  ws.frame(buildBinaryFrame(BinaryKind.RequestBody, id, new TextEncoder().encode("wrong way")));
  ws.deliver(new ArrayBuffer(3));
  ws.deliver(toBuffer(Uint8Array.from([9, ...new Uint8Array(16), 1, 2, 3])));
  ws.frame(buildBinaryFrame(BinaryKind.ReplyBody, id, new TextEncoder().encode("kept")));
  ws.frame({ t: "end", id });
  assert.equal(await res.text(), "kept");
});

test("a binary reply frame is parsed at the boundary into its request id and payload, and only a reply body is one", () => {
  const frame = parseGatewayReply(toBuffer(buildBinaryFrame(BinaryKind.ReplyBody, id, bytes)));
  assert.ok(frame.kind === "reply" && frame.frame.t === "data");
  assert.deepEqual(frame.frame.t === "data" && [frame.frame.id, [...frame.frame.bytes]], [id, [...bytes]]);
  assert.deepEqual(parseGatewayReply(toBuffer(buildBinaryFrame(BinaryKind.RequestBody, id, bytes))), { kind: "not-gateway" });
  assert.deepEqual(parseGatewayReply(new ArrayBuffer(4)), { kind: "not-gateway" });
  assert.deepEqual(parseGatewayReply(new ArrayBuffer(GATEWAY_FRAME_MAX_BYTES + 1)), { kind: "too-large" });
});

test("a request body of bytes is one request frame that says how many bytes follow, then those bytes as a binary frame", () => {
  const [head, body, ...more] = buildRequestFrames(id, "PUT", "/u/t", { "content-type": "application/octet-stream" }, bytes);
  assert.equal(more.length, 0);
  assert.deepEqual(JSON.parse(head as string), { t: "req", id, method: "PUT", path: "/u/t", headers: { "content-type": "application/octet-stream", "content-length": "700" }, body: "", [BODY_BYTES_FIELD]: 700 });
  assert.deepEqual(body, buildBinaryFrame(BinaryKind.RequestBody, id, bytes));
});

test("a request's content-length is the length of the body in the frames, whatever header the agent sent", () => {
  const stale = { "content-length": "9999", "content-type": "text/plain" };
  const text = JSON.parse(buildRequestFrames(id, "POST", "/token", stale, "é€")[0] as string) as { headers: Record<string, string> };
  assert.deepEqual(text.headers, { "content-length": "5", "content-type": "text/plain" });
  const binary = JSON.parse(buildRequestFrames(id, "PUT", "/u/t", stale, bytes)[0] as string) as { headers: Record<string, string> };
  assert.equal(binary.headers["content-length"], String(bytes.byteLength));
});

test("a text body and an empty body of bytes are each one request frame, with no byte count", () => {
  assert.deepEqual(buildRequestFrames(id, "POST", "/mcp", {}, "{}").map((frame) => JSON.parse(frame as string)), [{ t: "req", id, method: "POST", path: "/mcp", headers: { "content-length": "2" }, body: "{}" }]);
  assert.deepEqual(buildRequestFrames(id, "POST", "/u/t", {}, new Uint8Array()).map((frame) => JSON.parse(frame as string)), [{ t: "req", id, method: "POST", path: "/u/t", headers: {}, body: "" }]);
});

test("a body of four mebibytes is a binary frame four mebibytes and a header long, well under the frame cap", () => {
  const [, body] = buildRequestFrames(id, "POST", "/u/t", {}, new Uint8Array(4 * 1024 * 1024).fill(255));
  assert.equal((body as Uint8Array).byteLength, 4 * 1024 * 1024 + BINARY_HEADER_BYTES);
  assert.ok((body as Uint8Array).byteLength < GATEWAY_FRAME_MAX_BYTES);
});

test("the object takes a binary frame for its own request only when it is a request body for that id", () => {
  const body = buildBinaryFrame(BinaryKind.RequestBody, id, bytes);
  assert.deepEqual(parseRequestFrameFor(toBuffer(body), id), { kind: "request", frame: toBuffer(body) });
  const other = "ffffffffffffffffffffffffffffffff";
  assert.deepEqual(parseRequestFrameFor(toBuffer(body), other), { kind: "wrong" });
  assert.deepEqual(parseRequestFrameFor(toBuffer(buildBinaryFrame(BinaryKind.ReplyBody, id, bytes)), id), { kind: "wrong" });
  assert.deepEqual(parseRequestFrameFor(new ArrayBuffer(5), id), { kind: "wrong" });
  assert.deepEqual(parseRequestFrameFor(new ArrayBuffer(GATEWAY_FRAME_MAX_BYTES + 1), id), { kind: "too-large" });
});
