import type { Env } from "../env.ts";
import { buildTooLargeReply } from "./forward-input.ts";
import {
  buildCreditFrame, buildRequestFrames, GATEWAY_ACCOUNT_PARAM, GATEWAY_POLL_PARAM, GATEWAY_PURPOSE_PARAM, GatewayPurpose, GatewayClose, type GatewayFrame, FORWARDED_REQUEST_HEADERS, GATEWAY_SOCKET_PATH, isOverFrameCap, parseGatewayReply, REPLY_WINDOW_BYTES,
} from "./gateway-frame.ts";
import { AUTHORIZE_WAIT_PATH } from "./gateway-path.ts";
import { REQUEST_ID_BYTES } from "./gateway-binary.ts";
import { randomHex } from "../shared/logic.ts";
import { RelayEnd } from "../phone/connection-records.ts";
import { RelayRefusalKind } from "../phone/phone-status.ts";
import { ACCOUNT_PHONES_MAX } from "../owner/account-phones.ts";
import {
  buildRetryReply, GATEWAY_TIMEOUT, NOT_LINKED, PHONE_DISCONNECTED, OVER_LIMIT_STATUS, WAKE_TIMEOUT, WHY,
} from "./retry-reply.ts";
import { GATEWAY_WAKE_AWAITING, GATEWAY_WAKE_HEADER, type GatewayWakeOptions, isAwakeFrameFor, startWakeWait } from "./gateway-wake.ts";
import { SILENT_GRACE_MS, WAKE_TIMEOUT_MS } from "../phone/push-token.ts";

export const GATEWAY_REPLY_TIMEOUT_MS = 5 * 60_000;
export const GATEWAY_KEEP_ALIVE_MS = 15_000;
export const PHONE_SILENCE_MS = 20_000;
const PHONE_REFUSED_STATUS = 503;
const EVENT_STREAM = "text/event-stream";
const KEEP_ALIVE = new TextEncoder().encode(":\n\n");
const REPLY_OVERRUN_MAX_BYTES = REPLY_WINDOW_BYTES;
const CREDIT_BATCH_BYTES = REPLY_WINDOW_BYTES / 4;

export interface GatewaySocket {
  binaryType: "arraybuffer" | "blob";
  accept(): void;
  send(frame: GatewayFrame): void;
  close(code?: number, reason?: string): void;
  addEventListener(type: "message", listener: (event: { data: unknown }) => void): void;
  addEventListener(type: "close", listener: (event: { code?: number }) => void): void;
  addEventListener(type: "error", listener: () => void): void;
}

export interface GatewayTimings {
  replyTimeoutMs: number;
  keepAliveMs: number;
  deadlineMs?: number;
}

export interface RelayedReply {
  res: Response;
  refusal: RelayRefusalKind | null;
  mayHaveRun: boolean;
}

export type PhoneReply = { kind: "reply" } & RelayedReply | { kind: "not-linked" };

export async function saveRelayRefusal(env: Env, phoneId: string, reply: PhoneReply): Promise<void> {
  if (reply.kind === "not-linked") return saveEarlierInstallRefusal(env, phoneId);
  if (reply.refusal === null) return;
  await env.PHONE.get(env.PHONE.idFromName(phoneId)).saveRelayRefusal(reply.refusal);
}

async function saveEarlierInstallRefusal(env: Env, phoneId: string): Promise<void> {
  let current = phoneId;
  for (let hop = 0; hop < ACCOUNT_PHONES_MAX; hop++) {
    const replacement = await env.PHONE.get(env.PHONE.idFromName(current)).findReplacement();
    if (replacement === null || await env.PHONE.get(env.PHONE.idFromName(replacement)).saveEarlierInstallRefusal()) return;
    current = replacement;
  }
}

export async function forwardToOwnedPhone(
  env: Env, phoneId: string, account: string | null, method: string, url: URL, headers: Record<string, string>, body: string | Uint8Array,
  purpose = GatewayPurpose.Request,
  onEnd?: EndReport,
  replyTimeoutMs = GATEWAY_REPLY_TIMEOUT_MS,
  deadlineMs?: number,
  callerSignal?: AbortSignal,
): Promise<PhoneReply> {
  if (callerSignal?.aborted) return callerLeft(onEnd);
  const id = randomHex(REQUEST_ID_BYTES);
  const frames = buildRequestFrames(id, method, url.pathname + url.search, headers, body);
  if (frames.some(isOverFrameCap)) return { kind: "reply", res: buildTooLargeReply(), refusal: null, mayHaveRun: false };
  const stub = env.PHONE.get(env.PHONE.idFromName(phoneId));
  const query = new URLSearchParams({ id });
  const requiredOwner = env.OWNER_AUTH === "none" ? env.OWNER_AUTH : account;
  if (requiredOwner !== null) query.set(GATEWAY_ACCOUNT_PARAM, requiredOwner);
  if (purpose !== GatewayPurpose.Request) query.set(GATEWAY_PURPOSE_PARAM, purpose);
  if (purpose === GatewayPurpose.DeviceSet && url.pathname === AUTHORIZE_WAIT_PATH) query.set(GATEWAY_POLL_PARAM, "1");
  const opened = await stub.fetch(`https://phone${GATEWAY_SOCKET_PATH}?${query}`, { headers: { Upgrade: "websocket" } });
  if (!opened.webSocket && callerSignal?.aborted) return callerLeft(onEnd);
  if (opened.status === NOT_LINKED[0]) return { kind: "not-linked" };
  if (opened.status === 404) return { kind: "reply", res: buildRetryReply(...WHY.unknown), refusal: null, mayHaveRun: false };
  if (opened.status === OVER_LIMIT_STATUS) {
    return { kind: "reply", res: new Response(opened.body, opened), refusal: RelayRefusalKind.OverLimit, mayHaveRun: false };
  }
  if (!opened.webSocket) return { kind: "reply", res: buildOfflineReply(), refusal: null, mayHaveRun: false };
  const wake = opened.headers?.get(GATEWAY_WAKE_HEADER) === GATEWAY_WAKE_AWAITING
    ? { requestId: id, silentGraceMs: SILENT_GRACE_MS, wakeTimeoutMs: WAKE_TIMEOUT_MS, onEscalate: purpose === GatewayPurpose.FileLink ? null : () => stub.sendWakeAlert(id) }
    : undefined;
  const disconnectIfSilent = purpose === GatewayPurpose.FileLink ? undefined : () => stub.disconnectPhoneIfSilent();
  return { kind: "reply", ...await relayReplyWithRefusal(opened.webSocket, frames, { replyTimeoutMs, deadlineMs, keepAliveMs: GATEWAY_KEEP_ALIVE_MS }, wake, onEnd, disconnectIfSilent, callerSignal) };
}

export async function discardPhoneReply(res: Response): Promise<void> {
  await res.body?.cancel(res.status < 400 ? RelayEnd.End : RelayEnd.Failed);
}

export function buildForwardedHeaders(src: Headers, authorization: string | null): Record<string, string> {
  const out: Record<string, string> = authorization === null ? {} : { authorization };
  for (const name of FORWARDED_REQUEST_HEADERS) {
    const value = src.get(name);
    if (value !== null) out[name] = value;
  }
  return out;
}

type EndReport = (read: boolean | null) => Promise<void>;

async function reportEnd(onEnd: EndReport, read: boolean | null): Promise<void> {
  try { await onEnd(read); }
  catch { console.warn("Device read report failed"); }
}

async function callerLeft(onEnd?: EndReport): Promise<PhoneReply> {
  if (onEnd) await reportEnd(onEnd, null);
  return { kind: "reply", res: buildOfflineReply(), refusal: null, mayHaveRun: false };
}

export function relayReplyWithRefusal(
  ws: GatewaySocket, frames: readonly GatewayFrame[], timings: GatewayTimings, wake?: GatewayWakeOptions, onEnd?: EndReport,
  disconnectIfSilent?: () => Promise<void>, callerSignal?: AbortSignal,
): Promise<RelayedReply> {
  ws.binaryType = "arraybuffer";
  ws.accept();
  return new Promise<RelayedReply>((resolve) => {
    let hasStartedSending = false;
    let hasReplied = false;
    let body: ReadableStreamDefaultController<Uint8Array> | null = null;
    let isEventStream = false;
    let isAtEventBoundary = true;
    let keepAlive: ReturnType<typeof setTimeout> | null = null;
    let deadline: ReturnType<typeof setTimeout> | null = null;
    let silence: ReturnType<typeof setTimeout> | null = null;
    let isAwaitingWake = wake !== undefined;
    let wakeWait: { cancel(): void } | null = null;
    let isDone = false;
    let cancelled = false;
    let phoneBytes = 0;
    let creditedBytes = REPLY_WINDOW_BYTES;

    function onAbort(): void {
      if (!hasReplied) void finish(RelayEnd.CallerLeft);
    }

    function flushAndStartReplyTimer(): void {
      if (callerSignal?.aborted) return onAbort();
      const remainingMs = timings.deadlineMs === undefined ? timings.replyTimeoutMs : timings.deadlineMs - Date.now();
      if (remainingMs <= 0) {
        void finish(RelayEnd.Timeout);
        return;
      }
      deadline = setTimeout(() => finish(RelayEnd.Timeout), remainingMs);
      hasStartedSending = true;
      armSilenceCheck();
      try { for (const frame of frames) ws.send(frame); } catch { console.warn("Gateway request send failed"); finish(RelayEnd.Closed); }
    }

    function armSilenceCheck(): void {
      if (silence !== null) clearTimeout(silence);
      if (disconnectIfSilent === undefined || isDone) return;
      silence = setTimeout(async () => {
        try { await disconnectIfSilent(); } catch { console.warn("Phone silence check failed"); }
        armSilenceCheck();
      }, PHONE_SILENCE_MS);
    }

    function armKeepAlive(): void {
      if (keepAlive !== null) clearTimeout(keepAlive);
      if (!isEventStream || isDone) return;
      keepAlive = setTimeout(() => {
        if (isAtEventBoundary) body?.enqueue(KEEP_ALIVE);
        armKeepAlive();
      }, timings.keepAliveMs);
    }

    function enqueuePhoneBytes(controller: ReadableStreamDefaultController<Uint8Array>, bytes: Uint8Array): void {
      if (phoneBytes + bytes.byteLength > creditedBytes + REPLY_OVERRUN_MAX_BYTES) {
        console.warn("Phone sent past its reply credit");
        void finish(RelayEnd.Failed);
        return;
      }
      controller.enqueue(bytes);
      phoneBytes += bytes.byteLength;
    }

    function grantCredit(requestId: string, controller: ReadableStreamDefaultController<Uint8Array>): void {
      if (isDone || controller.desiredSize === null) return;
      const readBytes = phoneBytes - (REPLY_WINDOW_BYTES - controller.desiredSize);
      let owedBytes = readBytes + REPLY_WINDOW_BYTES - creditedBytes;
      while (owedBytes >= CREDIT_BATCH_BYTES) {
        const bytes = Math.min(owedBytes, REPLY_WINDOW_BYTES);
        try {
          ws.send(buildCreditFrame(requestId, bytes));
        } catch {
          console.warn("Gateway credit send failed");
          finish(RelayEnd.Closed);
          return;
        }
        creditedBytes += bytes;
        owedBytes -= bytes;
      }
    }

    async function finish(outcome: RelayEnd, read?: boolean): Promise<void> {
      if (isDone) return;
      isDone = true;
      callerSignal?.removeEventListener("abort", onAbort);
      wakeWait?.cancel();
      if (deadline !== null) clearTimeout(deadline);
      if (keepAlive !== null) clearTimeout(keepAlive);
      if (silence !== null) clearTimeout(silence);
      try { ws.close(GatewayClose.Normal, outcome); } catch { console.warn("Gateway socket close failed"); }
      if (onEnd) await reportEnd(onEnd, outcome === RelayEnd.End && hasReplied ? read ?? null : null);
      if (!hasReplied) return resolve(toUnansweredReply(outcome, hasStartedSending));
      if (body === null) return;
      if (outcome === RelayEnd.End && body.desiredSize !== null && !cancelled) body.close();
      else body.error(new Error(`gateway reply ${outcome}`));
    }

    ws.addEventListener("message", (event) => {
      if (isDone) return;
      if (isAwaitingWake && wake !== undefined) {
        if (!isAwakeFrameFor(event.data, wake.requestId)) return;
        isAwaitingWake = false;
        wakeWait?.cancel();
        flushAndStartReplyTimer();
        return;
      }
      const input = parseGatewayReply(event.data);
      if (input.kind !== "reply") return;
      armSilenceCheck();
      const reply = input.frame;
      if (reply.t === "head" && !hasReplied) {
        const isBodyless = reply.status === 204 || reply.status === 205 || reply.status === 304;
        const requestId = reply.id;
        const stream = isBodyless ? null : new ReadableStream<Uint8Array>({
          start(controller) { body = controller; },
          pull(controller) { grantCredit(requestId, controller); },
          cancel(reason: unknown) { cancelled = true; return finish(reason === RelayEnd.Failed || reason === RelayEnd.End ? reason : RelayEnd.CallerLeft); },
        }, { highWaterMark: REPLY_WINDOW_BYTES, size: (chunk) => chunk.byteLength });
        let res: Response;
        try {
          res = new Response(stream, { status: reply.status, headers: reply.headers });
        } catch {
          console.warn("Gateway reply invalid");
          return finish(RelayEnd.Failed);
        }
        hasReplied = true;
        resolve({ res, refusal: null, mayHaveRun: reply.status >= 500 && reply.status !== PHONE_REFUSED_STATUS });
        isEventStream = !isBodyless && (reply.headers["content-type"] ?? "").startsWith(EVENT_STREAM);
        armKeepAlive();
      } else if (reply.t === "chunk" && body !== null) {
        enqueuePhoneBytes(body, new TextEncoder().encode(reply.data));
        isAtEventBoundary = reply.data.endsWith("\n\n");
        armKeepAlive();
      } else if (reply.t === "data" && body !== null) {
        enqueuePhoneBytes(body, reply.bytes);
        armKeepAlive();
      } else if (reply.t === "end") {
        finish(reply.isFailed ? RelayEnd.Failed : RelayEnd.End, reply.readUntrusted);
      }
    });
    ws.addEventListener("close", (event) => finish(toRelayEnd(event?.code)));
    ws.addEventListener("error", () => finish(RelayEnd.Closed));
    callerSignal?.addEventListener("abort", onAbort);
    if (callerSignal?.aborted) return onAbort();
    if (wake !== undefined) {
      wakeWait = startWakeWait({ ...wake, onTimeout: () => finish(RelayEnd.WakeTimeout) });
    } else {
      flushAndStartReplyTimer();
    }
  });
}

function toRelayEnd(closeCode: number | undefined): RelayEnd {
  if (closeCode === GatewayClose.PhoneOffline) return RelayEnd.Offline;
  if (closeCode === GatewayClose.NotSent) return RelayEnd.NotSent;
  if (closeCode === GatewayClose.WakeRefused) return RelayEnd.WakeTimeout;
  return RelayEnd.Closed;
}

function toUnansweredReply(outcome: RelayEnd, hasStartedSending: boolean): RelayedReply {
  const mayHaveRun = hasStartedSending && outcome !== RelayEnd.NotSent;
  if (outcome === RelayEnd.Timeout) return { res: buildTimeoutReply(), refusal: RelayRefusalKind.NoAnswer, mayHaveRun };
  if (outcome === RelayEnd.WakeTimeout) return { res: buildRetryReply(...WAKE_TIMEOUT), refusal: RelayRefusalKind.WakeTimeout, mayHaveRun };
  const res = mayHaveRun ? buildRetryReply(...PHONE_DISCONNECTED) : buildOfflineReply();
  const isOffline = outcome === RelayEnd.Offline || outcome === RelayEnd.NotSent;
  return { res, refusal: isOffline ? RelayRefusalKind.Offline : null, mayHaveRun };
}

function buildOfflineReply(): Response {
  return buildRetryReply(...WHY.offline);
}

function buildTimeoutReply(): Response {
  return buildRetryReply(...GATEWAY_TIMEOUT);
}
