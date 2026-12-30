import {
  buildCancelFrame, buildCreditFrame, countFrameBytes, findRequestIdInTags, GATEWAY_REQUEST_TAG, GatewayClose, GatewayPurpose, type GatewayReplyFrame, parseRequestFrameFor, toRequestTag,
} from "./gateway-frame.ts";
import { buildAwakeFrame, GATEWAY_AWAITING_WAKE_TAG, GATEWAY_WAKE_AWAITING, GATEWAY_WAKE_HEADER } from "./gateway-wake.ts";
import { CallEnd, type EndedCall } from "../phone/connection-records.ts";
import type { WakeKind } from "../phone/push-token.ts";
import { type CallWakePushes, NO_WAKE_PUSHES, parseCallWakePushes, type WakePushRecord } from "../phone/wake-push-record.ts";
import { isFileLinkAnswerCounted } from "../usage/limits.ts";
import { isJsonObject } from "../shared/logic.ts";
import { toUtcDate, USAGE_FLUSH_BYTES, type UsageCounts } from "../usage/meter.ts";

interface RequestState {
  purpose: GatewayPurpose;
  isEnded: boolean;
  isHeadSeen: boolean;
  isAwaitingWake: boolean;
  isWoken: boolean;
  isSent: boolean;
  startedAtMs: number;
  firstFrameAtMs: number | null;
  lastFrameAtMs: number | null;
  socketOpenedAtMs: number | null;
  pendingBytes: number;
  pendingSinceMs: number;
  activityDeadlineMs: number;
  wakePushes: CallWakePushes;
}

export interface ForwardedReply {
  flushes: UsageFlush[];
  isFileLinkAnswered: boolean;
}

export interface UsageFlush {
  id: string;
  purpose: GatewayPurpose;
  usage: UsageCounts;
  atMs: number;
}

export interface CallWatcher {
  findPhoneSocketOpenedAtMs(): number | null;
  recordCall(call: EndedCall): void;
}

export class GatewaySockets {
  constructor(
    private readonly ctx: DurableObjectState,
    private readonly sendToPhone: (frame: string | ArrayBuffer, purpose?: GatewayPurpose, approval?: boolean) => boolean,
    private readonly nowMs: () => number = Date.now,
    private readonly watcher: CallWatcher,
  ) {}

  accept(id: string, purpose: GatewayPurpose): Response {
    return this.acceptSocket(id, purpose, false);
  }

  acceptAwaitingWake(id: string, purpose: GatewayPurpose): Response {
    return this.acceptSocket(id, purpose, true);
  }

  private acceptSocket(id: string, purpose: GatewayPurpose, isAwaitingWake: boolean): Response {
    const pair = new WebSocketPair();
    const tags = isAwaitingWake
      ? [GATEWAY_REQUEST_TAG, toRequestTag(id), GATEWAY_AWAITING_WAKE_TAG]
      : [GATEWAY_REQUEST_TAG, toRequestTag(id)];
    this.ctx.acceptWebSocket(pair[1], tags);
    const now = this.nowMs();
    pair[1].serializeAttachment({
      purpose,
      isEnded: false,
      isHeadSeen: false,
      isAwaitingWake,
      isWoken: isAwaitingWake,
      isSent: false,
      startedAtMs: now,
      firstFrameAtMs: null,
      lastFrameAtMs: null,
      socketOpenedAtMs: null,
      pendingBytes: 0,
      pendingSinceMs: now,
      activityDeadlineMs: 0,
      wakePushes: NO_WAKE_PUSHES,
    } satisfies RequestState);
    return isAwaitingWake
      ? new Response(null, { status: 101, webSocket: pair[0], headers: { [GATEWAY_WAKE_HEADER]: GATEWAY_WAKE_AWAITING } })
      : new Response(null, { status: 101, webSocket: pair[0] });
  }

  hasAwaitingWake(): boolean {
    return this.ctx.getWebSockets(GATEWAY_AWAITING_WAKE_TAG).some((ws) => this.isAwaitingSocket(ws));
  }

  isAwaitingWake(id: string): boolean {
    return this.findWaitingPushes(id) !== null;
  }

  findWaitingActivity(nowMs: number) {
    for (const ws of this.ctx.getWebSockets(GATEWAY_AWAITING_WAKE_TAG)) {
      const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
      const start = state.wakePushes.liveactivity;
      if (state.isEnded || !state.isAwaitingWake || !start || state.activityDeadlineMs <= nowMs) continue;
      const id = this.findRequestId(ws);
      if (id !== null) return { id, sentAtMs: start.atMs, deadlineMs: state.activityDeadlineMs };
    }
    return null;
  }

  findWaitingPushes(id: string): CallWakePushes | null {
    return this.findWaitingRequest(id)?.wakePushes ?? null;
  }

  findWaitingRequest(id: string): RequestState | null {
    for (const ws of this.ctx.getWebSockets(toRequestTag(id))) {
      const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
      if (state.isAwaitingWake && !state.isEnded) return state;
    }
    return null;
  }

  notifyPhoneAwake(): void {
    for (const ws of this.ctx.getWebSockets(GATEWAY_AWAITING_WAKE_TAG)) {
      const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
      if (state.isEnded || !state.isAwaitingWake) continue;
      const id = this.findRequestId(ws);
      if (id === null) continue;
      ws.serializeAttachment({ ...state, isAwaitingWake: false } satisfies RequestState);
      try { ws.send(buildAwakeFrame(id)); } catch { console.warn("Gateway awake send failed"); }
    }
  }

  recordWakePush(id: string, kind: WakeKind, push: WakePushRecord, deadlineMs?: number): void {
    for (const ws of this.ctx.getWebSockets(toRequestTag(id))) {
      const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
      if (!state.isEnded) ws.serializeAttachment({ ...state, activityDeadlineMs: deadlineMs ?? state.activityDeadlineMs, wakePushes: { ...state.wakePushes, [kind]: push } } satisfies RequestState);
    }
  }

  closeAllAwaitingWake(code: GatewayClose, reason: string): UsageFlush[] {
    return this.ctx.getWebSockets(GATEWAY_AWAITING_WAKE_TAG)
      .filter((ws) => this.isAwaitingSocket(ws))
      .flatMap((ws) => this.closeEnded(ws, this.findRequestId(ws) ?? "", CallEnd.Offline, code, reason));
  }

  refuseAwaitingWake(id: string): UsageFlush[] {
    return this.ctx.getWebSockets(toRequestTag(id))
      .filter((ws) => this.isAwaitingSocket(ws))
      .flatMap((ws) => this.closeEnded(ws, id, CallEnd.WakeTimeout, GatewayClose.WakeRefused, "wake refused"));
  }

  refuseAllAwaitingWake(): UsageFlush[] {
    return this.ctx.getWebSockets(GATEWAY_AWAITING_WAKE_TAG).flatMap((ws) => this.refuseAwaitingWake(this.findRequestId(ws) ?? ""));
  }

  findRequestId(ws: WebSocket): string | null {
    return findRequestIdInTags(this.ctx.getTags(ws));
  }

  forwardRequest(ws: WebSocket, id: string, raw: string | ArrayBuffer): UsageFlush[] {
    const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
    if (state.isEnded) return [];
    if (state.isAwaitingWake) {
      return this.closeEnded(ws, id, CallEnd.Failed, GatewayClose.WrongRequest, "wrong request");
    }
    const input = parseRequestFrameFor(raw, id);
    if (input.kind === "too-large") return this.closeEnded(ws, id, CallEnd.Failed, GatewayClose.FrameTooLarge, "too large");
    if (input.kind === "wrong") return this.closeEnded(ws, id, CallEnd.Failed, GatewayClose.WrongRequest, "wrong request");
    if (input.kind === "credit") return this.forwardCredit(ws, id, input.bytes);
    if (!this.sendToPhone(input.frame, state.purpose, input.approval)) return this.closeEnded(ws, id, CallEnd.Offline, GatewayClose.PhoneOffline, "offline");
    if (!state.isSent) ws.serializeAttachment({ ...state, isSent: true, socketOpenedAtMs: this.watcher.findPhoneSocketOpenedAtMs() } satisfies RequestState);
    return this.addBytes(ws, id, countFrameBytes(input.frame));
  }

  private forwardCredit(ws: WebSocket, id: string, bytes: number): UsageFlush[] {
    if (this.sendToPhone(buildCreditFrame(id, bytes))) return [];
    return this.closeEnded(ws, id, CallEnd.Closed, GatewayClose.PhoneOffline, "offline");
  }

  forwardReply(frame: GatewayReplyFrame, raw: string | ArrayBuffer): ForwardedReply {
    const forwarded: ForwardedReply = { flushes: [], isFileLinkAnswered: false };
    for (const ws of this.ctx.getWebSockets(toRequestTag(frame.id))) {
      if (!this.isOpen(ws)) continue;
      this.markPhoneFrame(ws);
      forwarded.flushes.push(...this.addBytes(ws, frame.id, countFrameBytes(raw)));
      try { ws.send(raw); } catch { console.warn("Gateway reply send failed"); }
      if (frame.t === "head" && this.markHead(ws, frame.status)) forwarded.isFileLinkAnswered = true;
      if (frame.t === "end") forwarded.flushes.push(...this.markEnded(ws, frame.id, frame.isFailed ? CallEnd.Failed : CallEnd.Answered));
    }
    return forwarded;
  }

  cancelUnended(ws: WebSocket, id: string, end: CallEnd): UsageFlush[] {
    const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
    if (state.isEnded) return [];
    if (!state.isAwaitingWake) this.sendToPhone(buildCancelFrame(id));
    return this.markEnded(ws, id, end);
  }

  replyToRequestClose(ws: WebSocket): void {
    if (this.findRequestId(ws) === null) return;
    try { ws.close(GatewayClose.Normal, "closed"); } catch { console.warn("Gateway socket close failed"); }
  }

  cutOverLimit(id: string): UsageFlush[] {
    return this.ctx.getWebSockets(toRequestTag(id)).filter((ws) => this.isOpen(ws)).flatMap((ws) => {
      this.sendToPhone(buildCancelFrame(id));
      return this.closeEnded(ws, id, CallEnd.OverLimit, GatewayClose.OverLimit, "over limit");
    });
  }

  private isOpen(ws: WebSocket): boolean {
    return !parseRequestState(ws.deserializeAttachment(), this.nowMs()).isEnded;
  }

  private isAwaitingSocket(ws: WebSocket): boolean {
    const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
    return !state.isEnded && state.isAwaitingWake;
  }

  closeAllForGonePhone(end: CallEnd.Closed | CallEnd.Silent = CallEnd.Closed): UsageFlush[] {
    return this.ctx.getWebSockets(GATEWAY_REQUEST_TAG)
      .filter((ws) => this.isOpen(ws) && !this.isAwaitingSocket(ws))
      .flatMap((ws) => this.closeEnded(ws, this.findRequestId(ws) ?? "", end, GatewayClose.PhoneOffline, "offline"));
  }

  closeAllForDeletedPhone(): UsageFlush[] {
    return this.ctx.getWebSockets(GATEWAY_REQUEST_TAG)
      .flatMap((ws) => this.closeEnded(ws, this.findRequestId(ws) ?? "", CallEnd.Closed, GatewayClose.PhoneOffline, "offline"));
  }

  cancelAllForReleasedPhone(): UsageFlush[] {
    return this.ctx.getWebSockets(GATEWAY_REQUEST_TAG).filter((ws) => this.isOpen(ws)).flatMap((ws) => {
      const id = this.findRequestId(ws) ?? "";
      const isAwaiting = this.isAwaitingSocket(ws);
      if (!isAwaiting) this.sendToPhone(buildCancelFrame(id));
      return this.closeEnded(ws, id, isAwaiting ? CallEnd.Offline : CallEnd.Closed, GatewayClose.PhoneOffline, "offline");
    });
  }

  private closeEnded(ws: WebSocket, id: string, end: CallEnd, code: GatewayClose, reason: string): UsageFlush[] {
    const flushes = this.markEnded(ws, id, end);
    const isUnsent = code === GatewayClose.PhoneOffline && !parseRequestState(ws.deserializeAttachment(), this.nowMs()).isSent;
    try { ws.close(isUnsent ? GatewayClose.NotSent : code, reason); } catch { console.warn("Gateway socket close failed"); }
    return flushes;
  }

  private markPhoneFrame(ws: WebSocket): void {
    const now = this.nowMs();
    const state = parseRequestState(ws.deserializeAttachment(), now);
    ws.serializeAttachment({ ...state, firstFrameAtMs: state.firstFrameAtMs ?? now, lastFrameAtMs: now } satisfies RequestState);
  }

  private markHead(ws: WebSocket, status: number): boolean {
    const state = parseRequestState(ws.deserializeAttachment(), this.nowMs());
    if (state.isEnded || state.isHeadSeen) return false;
    ws.serializeAttachment({ ...state, isHeadSeen: true } satisfies RequestState);
    return state.purpose === GatewayPurpose.FileLink && isFileLinkAnswerCounted(status);
  }

  private markEnded(ws: WebSocket, id: string, end: CallEnd): UsageFlush[] {
    const now = this.nowMs();
    const state = parseRequestState(ws.deserializeAttachment(), now);
    if (state.isEnded) return [];
    ws.serializeAttachment({ ...state, isEnded: true, pendingBytes: 0 } satisfies RequestState);
    this.watcher.recordCall({ ...state, id, end });
    const durationMs = Math.max(0, now - state.startedAtMs);
    if (isSameDay(state.pendingSinceMs, now)) return [{ id, purpose: state.purpose, usage: { requests: 0, bytes: state.pendingBytes, durationMs }, atMs: now }];
    return [buildBytesFlush(id, state), { id, purpose: state.purpose, usage: { requests: 0, bytes: 0, durationMs }, atMs: now }];
  }

  private addBytes(ws: WebSocket, id: string, bytes: number): UsageFlush[] {
    const now = this.nowMs();
    const state = parseRequestState(ws.deserializeAttachment(), now);
    const flushes: UsageFlush[] = [];
    let pending = { pendingBytes: state.pendingBytes, pendingSinceMs: state.pendingSinceMs };
    if (pending.pendingBytes > 0 && !isSameDay(pending.pendingSinceMs, now)) {
      flushes.push(buildBytesFlush(id, { ...state, ...pending }));
      pending = { pendingBytes: 0, pendingSinceMs: now };
    }
    if (pending.pendingBytes === 0) pending.pendingSinceMs = now;
    pending.pendingBytes += bytes;
    if (pending.pendingBytes >= USAGE_FLUSH_BYTES) {
      flushes.push(buildBytesFlush(id, { ...state, ...pending }));
      pending = { pendingBytes: 0, pendingSinceMs: now };
    }
    ws.serializeAttachment({ ...state, ...pending } satisfies RequestState);
    return flushes;
  }
}

function buildBytesFlush(id: string, state: RequestState): UsageFlush {
  return { id, purpose: state.purpose, usage: { requests: 0, bytes: state.pendingBytes, durationMs: 0 }, atMs: state.pendingSinceMs };
}

function isSameDay(aMs: number, bMs: number): boolean {
  return toUtcDate(aMs) === toUtcDate(bMs);
}

function parseRequestState(value: unknown, nowMs: number): RequestState {
  const { purpose, isEnded, isHeadSeen, isAwaitingWake, isWoken, isSent, startedAtMs, firstFrameAtMs, lastFrameAtMs, socketOpenedAtMs, pendingBytes, pendingSinceMs, activityDeadlineMs, wakePushes } = isJsonObject(value) ? value : {};
  return {
    purpose: Object.values(GatewayPurpose).find((known) => known === purpose) ?? GatewayPurpose.Request,
    isEnded: isEnded === true,
    isHeadSeen: isHeadSeen === true,
    isAwaitingWake: isAwaitingWake === true,
    isWoken: isWoken === true,
    isSent: isSent === true,
    startedAtMs: typeof startedAtMs === "number" ? startedAtMs : nowMs,
    firstFrameAtMs: typeof firstFrameAtMs === "number" ? firstFrameAtMs : null,
    lastFrameAtMs: typeof lastFrameAtMs === "number" ? lastFrameAtMs : null,
    socketOpenedAtMs: typeof socketOpenedAtMs === "number" ? socketOpenedAtMs : null,
    pendingBytes: typeof pendingBytes === "number" ? pendingBytes : 0,
    pendingSinceMs: typeof pendingSinceMs === "number" ? pendingSinceMs : nowMs,
    activityDeadlineMs: typeof activityDeadlineMs === "number" ? activityDeadlineMs : 0,
    wakePushes: parseCallWakePushes(wakePushes),
  };
}
