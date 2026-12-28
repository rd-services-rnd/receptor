import { type ApnsSender, type ApnsSendResult, createApnsSender, parseApnsConfig } from "./apns.ts";
import { getSharedApnsToken } from "./shared-apns-token.ts";
import type { Env } from "../env.ts";
import { GatewayClose, type GatewayPurpose } from "../gateway/gateway-frame.ts";
import type { GatewaySockets } from "../gateway/gateway-sockets.ts";
import { parsePushTokenRegistration, WakeKind } from "./push-token.ts";
import {
  clearSilentDebounce, decideWakePush, parseStoredPushWake, type PushWakeState, recordApnsThrottled, recordWakePushSent, WakePushDecision,
} from "./wake-limit.ts";
import { StorageKey } from "../storage/storage-key.ts";
import { buildWakePushRecord, WakePushOutcome, type WakePushRecord } from "./wake-push-record.ts";

const OUTCOME_BY_DECISION: Record<WakePushDecision, WakePushOutcome> = {
  [WakePushDecision.Send]: WakePushOutcome.Sent,
  [WakePushDecision.AlreadySent]: WakePushOutcome.AlreadySent,
  [WakePushDecision.Limited]: WakePushOutcome.Limited,
};

const HTTP_OK = 200;
const HTTP_TOO_MANY_REQUESTS = 429;

interface WakeEdges {
  storage: DurableObjectStorage;
  apns: ApnsSender | null;
  gateway: GatewaySockets;
  nowMs: () => number;
  hasPhoneSockets: () => boolean;
  findPhoneId: () => Promise<string | null>;
}

export interface WakeDispatchInput {
  storage: DurableObjectStorage;
  apns: ApnsSender;
  gateway: GatewaySockets;
  phoneId: string;
  requestId: string;
  kind: WakeKind;
  nowMs: () => number;
  stillWaiting: () => boolean;
}

export function resolveApnsSender(env: Env, nowMs: () => number, injected?: ApnsSender): ApnsSender | null {
  if (injected) return injected;
  const config = parseApnsConfig(env);
  return config.kind === "configured" ? createApnsSender(config.config, () => getSharedApnsToken(env.APNS_TOKEN), { nowMs }) : null;
}

function toAnsweredWakePush(result: ApnsSendResult, atMs: number): WakePushRecord {
  const sent = buildWakePushRecord(WakePushOutcome.Sent, atMs);
  switch (result.kind) {
    case "sent": return { ...sent, apnsStatus: HTTP_OK, apnsUniqueId: result.uniqueId };
    case "throttled": return { ...sent, apnsStatus: HTTP_TOO_MANY_REQUESTS, apnsReason: result.reason };
    case "invalid-token": return { ...sent, apnsStatus: result.status, apnsReason: result.reason };
    case "failed": return result.status === null
      ? buildWakePushRecord(WakePushOutcome.NoAnswer, atMs)
      : { ...sent, apnsStatus: result.status, apnsReason: result.reason };
  }
}

export class PhoneWakeQueue {
  private chain: Promise<void> = Promise.resolve();

  constructor(private readonly ctx: { waitUntil?: (promise: Promise<unknown>) => void }) {}

  private runSerialized<T>(fn: () => Promise<T>): Promise<T> {
    const next = this.chain.then(fn, fn);
    this.chain = next.then(() => {}, () => {});
    return next;
  }

  async allowNextSilentPush(storage: DurableObjectStorage): Promise<void> {
    await this.runSerialized(() => this.updateWakeState(storage, clearSilentDebounce));
  }

  private async updateWakeState(storage: DurableObjectStorage, update: (state: PushWakeState) => PushWakeState): Promise<void> {
    const stored = await storage.get<unknown>(StorageKey.PushWake);
    if (stored !== undefined) await storage.put(StorageKey.PushWake, update(parseStoredPushWake(stored)));
  }

  private dispatchInBackground(input: WakeDispatchInput): void {
    const task = this.dispatch(input).catch(() => { console.warn("Wake push dispatch failed"); });
    if (typeof this.ctx.waitUntil === "function") this.ctx.waitUntil(task);
  }

  async sendAlert(params: WakeEdges & { requestId: string }): Promise<void> {
    if (params.hasPhoneSockets() || params.apns === null || !params.gateway.isAwaitingWake(params.requestId)) return;
    const phoneId = await params.findPhoneId();
    if (phoneId === null) return;
    await this.dispatch({
      storage: params.storage, apns: params.apns, gateway: params.gateway, phoneId, requestId: params.requestId,
      kind: WakeKind.Alert, nowMs: params.nowMs,
      stillWaiting: () => !params.hasPhoneSockets() && params.gateway.isAwaitingWake(params.requestId),
    });
  }

  async openGatewaySocket(params: WakeEdges & { id: string; purpose: GatewayPurpose }): Promise<Response> {
    if (params.hasPhoneSockets() || params.apns === null) return params.gateway.accept(params.id, params.purpose);
    const token = parsePushTokenRegistration(await params.storage.get<unknown>(StorageKey.PushToken));
    const phoneId = token === null ? null : await params.findPhoneId();
    if (params.hasPhoneSockets() || token === null || phoneId === null) {
      return params.gateway.accept(params.id, params.purpose);
    }
    const res = params.gateway.acceptAwaitingWake(params.id, params.purpose);
    this.dispatchInBackground({
      storage: params.storage, apns: params.apns, gateway: params.gateway, phoneId, requestId: params.id,
      kind: WakeKind.Background, nowMs: params.nowMs,
      stillWaiting: () => !params.hasPhoneSockets() && params.gateway.isAwaitingWake(params.id),
    });
    return res;
  }

  private async dispatch(input: WakeDispatchInput): Promise<void> {
    const claim = await this.runSerialized(async () => {
      if (!input.stillWaiting()) return null;
      const token = parsePushTokenRegistration(await input.storage.get<unknown>(StorageKey.PushToken));
      if (token === null) return null;
      const wakeState = parseStoredPushWake(await input.storage.get<unknown>(StorageKey.PushWake));
      const now = input.nowMs();
      if (!input.stillWaiting()) return null;
      const decision = decideWakePush(wakeState, input.kind, now);
      input.gateway.recordWakePush(input.requestId, input.kind, buildWakePushRecord(OUTCOME_BY_DECISION[decision], now));
      if (decision === WakePushDecision.Limited && input.kind === WakeKind.Background) input.gateway.refuseAwaitingWake(input.requestId);
      if (decision !== WakePushDecision.Send) return null;
      await input.storage.put(StorageKey.PushWake, recordWakePushSent(wakeState, input.kind, now));
      return { ...token, sentAtMs: now };
    });
    if (claim === null) return;
    const result = await input.apns.send({
      deviceToken: claim.apnsToken,
      apnsEnv: claim.apnsEnv,
      wakeId: input.requestId,
      wakeKind: input.kind,
      phoneId: input.phoneId,
      sentAtMs: claim.sentAtMs,
    });
    input.gateway.recordWakePush(input.requestId, input.kind, toAnsweredWakePush(result, claim.sentAtMs));
    if (result.kind === "throttled") {
      await this.runSerialized(() => this.updateWakeState(input.storage, (state) => recordApnsThrottled(state, input.nowMs())));
      if (input.kind === WakeKind.Background) input.gateway.refuseAllAwaitingWake();
      return;
    }
    if (result.kind !== "invalid-token") return;
    const isClaimRetired = await this.runSerialized(async () => {
      const current = parsePushTokenRegistration(await input.storage.get<unknown>(StorageKey.PushToken));
      if (current !== null && (current.apnsToken !== claim.apnsToken || current.apnsEnv !== claim.apnsEnv)) return false;
      await input.storage.delete([StorageKey.PushToken, StorageKey.PushWake]);
      return true;
    });
    if (isClaimRetired) input.gateway.closeAllAwaitingWake(GatewayClose.PhoneOffline, "offline");
  }
}
