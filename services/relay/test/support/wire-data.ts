import { BinaryKind, buildBinaryFrame } from "../../src/gateway/gateway-binary.ts";

export function replyBody(id: string, bytes: Uint8Array): Uint8Array {
  return buildBinaryFrame(BinaryKind.ReplyBody, id, bytes);
}

export function toWireData(frame: unknown): string | ArrayBuffer {
  if (!(frame instanceof Uint8Array)) return JSON.stringify(frame);
  return frame.buffer.slice(frame.byteOffset, frame.byteOffset + frame.byteLength) as ArrayBuffer;
}
