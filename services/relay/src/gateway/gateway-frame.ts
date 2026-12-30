import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { APPROVAL_HEADER, REFUSAL_HEADER } from "../approval/approval-reason.ts";
import { BinaryKind, buildBinaryFrame, parseBinaryFrame, REQUEST_ID_HEX_CHARS } from "./gateway-binary.ts";
import { GatewayPurpose } from "./gateway-purpose.ts";
import { parseClientName } from "../shared/client-name.ts";
import { isJsonObject } from "../shared/logic.ts";
export const GATEWAY_FRAME_MAX_BYTES = 8 * 1024 * 1024;
export const GATEWAY_SOCKET_PATH = "/gateway";
export const GATEWAY_ACCOUNT_PARAM = "account";
export const GATEWAY_POLL_PARAM = "poll";
export const GATEWAY_PURPOSE_PARAM = "purpose";

export { GatewayPurpose };
export const GATEWAY_REQUEST_TAG = "gateway-request";

const REQUEST_ID = new RegExp(`^[0-9a-f]{${REQUEST_ID_HEX_CHARS}}$`);
const MAX_UTF8_BYTES_PER_CHAR = 3;

export const REPLY_WINDOW_BYTES = 1024 * 1024;
export const BODY_BYTES_FIELD = "bodyBytes";
export const END_FAILED_FIELD = "failed";

export const REQUEST_LENGTH_HEADER = "content-length";
export const FORWARDED_REQUEST_HEADERS: readonly string[] = [
  "accept", "content-type", "mcp-protocol-version", "mcp-session-id", "mcp-method", "mcp-name",
];
export const FORWARDED_REPLY_HEADERS: readonly string[] = [
  "content-type", "www-authenticate", "retry-after", "cache-control", "pragma", "mcp-session-id", "location", REFUSAL_HEADER,
  "content-disposition", "content-length", "content-security-policy", "referrer-policy", "x-frame-options",
];

export enum GatewayClose {
  Normal = 1000,
  PhoneOffline = 4003,
  WrongRequest = 4004,
  FrameTooLarge = 4005,
  OverLimit = 4006,
  WakeRefused = 4007,
}

export type GatewayReplyFrame =
  | { t: "head"; id: string; status: number; headers: Record<string, string> }
  | { t: "chunk"; id: string; data: string }
  | { t: "data"; id: string; bytes: Uint8Array }
  | { t: "end"; id: string; isFailed: boolean; readUntrusted?: boolean };

export type GatewayFrame = string | Uint8Array;

export const CONNECTION_ENDED = "connection_ended";
export const CONNECTION_AWAITED = "connection_awaited";

export interface AwaitedApp {
  ref: string;
  name: string;
  isCardNeeded: boolean;
}

export type GatewayReplyInput = { kind: typeof CONNECTION_ENDED; ref: string } | { kind: typeof CONNECTION_AWAITED; app: AwaitedApp } | { kind: "not-gateway" } | { kind: "too-large" } | { kind: "reply"; frame: GatewayReplyFrame };

export type GatewayRequestInput = { kind: "request"; frame: string | ArrayBuffer; approval?: boolean } | { kind: "credit"; bytes: number } | { kind: "too-large" } | { kind: "wrong" };

export function parseRequestId(value: unknown): string | null {
  return typeof value === "string" && REQUEST_ID.test(value) ? value : null;
}

export function toRequestTag(id: string): string {
  return `${GATEWAY_REQUEST_TAG}:${id}`;
}

export function findRequestIdInTags(tags: readonly string[]): string | null {
  const prefix = `${GATEWAY_REQUEST_TAG}:`;
  const tag = tags.find((t) => t.startsWith(prefix));
  return tag ? parseRequestId(tag.slice(prefix.length)) : null;
}

export function buildRequestFrames(id: string, method: string, path: string, headers: Record<string, string>, body: string | Uint8Array): GatewayFrame[] {
  const length = typeof body === "string" ? countUtf8Bytes(body) : body.byteLength;
  const sized = buildSizedHeaders(headers, length);
  if (typeof body === "string") return [JSON.stringify({ t: "req", id, method, path, headers: sized, body })];
  if (length === 0) return [JSON.stringify({ t: "req", id, method, path, headers: sized, body: "" })];
  return [JSON.stringify({ t: "req", id, method, path, headers: sized, body: "", [BODY_BYTES_FIELD]: length }), buildBinaryFrame(BinaryKind.RequestBody, id, body)];
}

export const ROUTE_READY_FIELD = "connectionReady";

export function buildRouteFrame(prefix: string): string {
  return JSON.stringify({ t: "route", prefix, [ROUTE_READY_FIELD]: true });
}

export function buildConnectionReadyFrame(ref: string): string {
  return JSON.stringify({ t: "connection_ready", ref });
}

export const OWNER_ACCOUNT_FIELD = "account";

export type PhoneOwner = { isLinked: false } | { isLinked: true; accountEmail: string | null };

export function buildOwnerFrame(owner: PhoneOwner): string {
  const account = owner.isLinked && owner.accountEmail !== null ? { [OWNER_ACCOUNT_FIELD]: owner.accountEmail } : {};
  return JSON.stringify({ t: "owner", linked: owner.isLinked, ...account });
}

export function buildCancelFrame(id: string): string {
  return JSON.stringify({ t: "cancel", id });
}

export function buildCreditFrame(id: string, bytes: number): string {
  return JSON.stringify({ t: "credit", id, bytes });
}

function buildSizedHeaders(headers: Record<string, string>, length: number): Record<string, string> {
  return length > 0 ? { ...headers, [REQUEST_LENGTH_HEADER]: String(length) } : headers;
}

export function parseRequestFrameFor(raw: string | ArrayBuffer, id: string): GatewayRequestInput {
  if (isOverFrameCap(raw)) return recordFrameTooLarge();
  if (typeof raw !== "string") {
    const frame = parseBinaryFrame(raw);
    return frame !== null && frame.kind === BinaryKind.RequestBody && frame.id === id ? { kind: "request", frame: raw } : { kind: "wrong" };
  }
  try {
    const frame: unknown = JSON.parse(raw);
    if (!isJsonObject(frame) || frame.id !== id) return { kind: "wrong" };
    if (frame.t === "req") {
      const approval = isJsonObject(frame.headers) && Object.hasOwn(frame.headers, APPROVAL_HEADER);
      return { kind: "request", frame: raw, ...(approval && { approval }) };
    }
    return frame.t === "credit" && isCreditBytes(frame.bytes) ? { kind: "credit", bytes: frame.bytes } : { kind: "wrong" };
  } catch {
    console.warn("Invalid gateway request frame");
    return { kind: "wrong" };
  }
}

export function parseGatewayReply(raw: unknown): GatewayReplyInput {
  if (raw instanceof ArrayBuffer) return parseBinaryReply(raw);
  if (typeof raw !== "string") return { kind: "not-gateway" };
  if (isOverFrameCap(raw)) return recordFrameTooLarge();
  const frame = parseJsonOrLeaveToPhoneParser(raw);
  if (!isJsonObject(frame)) return { kind: "not-gateway" };
  if (frame.t === CONNECTION_ENDED && typeof frame.ref === "string" && CONNECTION_REF.test(frame.ref)) {
    return { kind: CONNECTION_ENDED, ref: frame.ref };
  }
  if (frame.t === CONNECTION_AWAITED) return parseAwaitedApp(frame);
  const id = parseRequestId(frame.id);
  if (id === null) return { kind: "not-gateway" };
  if (frame.t === "head" && isStatus(frame.status) && isJsonObject(frame.headers)) {
    return { kind: "reply", frame: { t: "head", id, status: frame.status, headers: pickReplyHeaders(frame.headers) } };
  }
  if (frame.t === "chunk" && typeof frame.data === "string") return { kind: "reply", frame: { t: "chunk", id, data: frame.data } };
  if (frame.t === "end") {
    const isFailed = parseEndFailure(frame[END_FAILED_FIELD]);
    const report = typeof frame.readUntrusted === "boolean" ? { readUntrusted: frame.readUntrusted } : {};
    return isFailed === null ? { kind: "not-gateway" } : { kind: "reply", frame: { t: "end", id, isFailed, ...report } };
  }
  return { kind: "not-gateway" };
}

export function countUtf8Bytes(text: string): number {
  return new TextEncoder().encode(text).byteLength;
}

export function countFrameBytes(frame: string | ArrayBuffer | Uint8Array): number {
  return typeof frame === "string" ? countUtf8Bytes(frame) : frame.byteLength;
}

function parseBinaryReply(raw: ArrayBuffer): GatewayReplyInput {
  if (isOverFrameCap(raw)) return recordFrameTooLarge();
  const frame = parseBinaryFrame(raw);
  if (frame === null || frame.kind !== BinaryKind.ReplyBody) {
    console.warn("Invalid gateway binary frame");
    return { kind: "not-gateway" };
  }
  return { kind: "reply", frame: { t: "data", id: frame.id, bytes: frame.payload } };
}

function recordFrameTooLarge(): { kind: "too-large" } {
  console.warn("Gateway frame too large");
  return { kind: "too-large" };
}

export function isOverFrameCap(frame: string | ArrayBuffer | Uint8Array): boolean {
  if (typeof frame !== "string") return frame.byteLength > GATEWAY_FRAME_MAX_BYTES;
  return frame.length > GATEWAY_FRAME_MAX_BYTES
    || (frame.length * MAX_UTF8_BYTES_PER_CHAR > GATEWAY_FRAME_MAX_BYTES && countUtf8Bytes(frame) > GATEWAY_FRAME_MAX_BYTES);
}

function parseJsonOrLeaveToPhoneParser(raw: string): unknown {
  try { return JSON.parse(raw); } catch { return null; }
}

function pickReplyHeaders(headers: Record<string, unknown>): Record<string, string> {
  const out: Record<string, string> = {};
  for (const [name, value] of Object.entries(headers)) {
    const lower = name.toLowerCase();
    if (FORWARDED_REPLY_HEADERS.includes(lower) && typeof value === "string") out[lower] = value;
  }
  return out;
}

function parseAwaitedApp({ ref, name, needsCard }: Record<string, unknown>): GatewayReplyInput {
  const appName = typeof name === "string" ? parseClientName(name) : null;
  if (typeof ref !== "string" || !CONNECTION_REF.test(ref) || appName === null || typeof needsCard !== "boolean") return { kind: "not-gateway" };
  return { kind: CONNECTION_AWAITED, app: { ref, name: appName, isCardNeeded: needsCard } };
}

function parseEndFailure(value: unknown): boolean | null {
  if (value === undefined) return false;
  return value === true ? true : null;
}

function isCreditBytes(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= 1 && value <= REPLY_WINDOW_BYTES;
}

function isStatus(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= 200 && value <= 599;
}
