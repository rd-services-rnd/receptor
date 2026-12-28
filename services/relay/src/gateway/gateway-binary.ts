export const REQUEST_ID_BYTES = 16;
const BYTE_HEX_CHARS = 2;

export const REQUEST_ID_HEX_CHARS = REQUEST_ID_BYTES * BYTE_HEX_CHARS;
export const BINARY_HEADER_BYTES = 1 + REQUEST_ID_BYTES;

export enum BinaryKind {
  RequestBody = 1,
  ReplyBody = 2,
}

const BINARY_KINDS: readonly BinaryKind[] = [BinaryKind.RequestBody, BinaryKind.ReplyBody];

export interface BinaryFrame {
  kind: BinaryKind;
  id: string;
  payload: Uint8Array;
}

export function buildBinaryFrame(kind: BinaryKind, id: string, payload: Uint8Array): Uint8Array {
  const frame = new Uint8Array(BINARY_HEADER_BYTES + payload.byteLength);
  frame[0] = kind;
  frame.set(toIdBytes(id), 1);
  frame.set(payload, BINARY_HEADER_BYTES);
  return frame;
}

export function parseBinaryFrame(raw: ArrayBuffer): BinaryFrame | null {
  if (raw.byteLength < BINARY_HEADER_BYTES) return null;
  const kind = parseBinaryKind(new Uint8Array(raw, 0, 1)[0]);
  if (kind === null) return null;
  return { kind, id: toIdHex(new Uint8Array(raw, 1, REQUEST_ID_BYTES)), payload: new Uint8Array(raw, BINARY_HEADER_BYTES) };
}

function parseBinaryKind(code: number): BinaryKind | null {
  return BINARY_KINDS.find((known) => known === code) ?? null;
}

function toIdBytes(id: string): Uint8Array {
  const bytes = new Uint8Array(REQUEST_ID_BYTES);
  for (let i = 0; i < REQUEST_ID_BYTES; i++) bytes[i] = parseInt(id.slice(i * BYTE_HEX_CHARS, (i + 1) * BYTE_HEX_CHARS), 16);
  return bytes;
}

function toIdHex(bytes: Uint8Array): string {
  return Array.from(bytes, (byte) => byte.toString(16).padStart(BYTE_HEX_CHARS, "0")).join("");
}
