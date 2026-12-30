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

interface WakeDispatchInput {
  apns: ApnsSender;
  phoneId: string;
  wakeId: string;
  kind: WakeKind;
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

  constructor(private readonly ctx: { waitUntil?: (promise: Promise<unknown>) => void }, private readonly edges: WakeEdges) {}

  private runSerialized<T>(fn: () => Promise<T>): Promise<T> {
    const next = this.chain.then(fn, fn);
    this.chain = next.then(() => {}, () => {});
    return next;
  }

  canWake(): boolean {
    return this.edges.apns !== null && parsePushTokenRegistration(this.edges.storage.kv.get(StorageKey.PushToken)) !== null;
  }

  async allowNextSilentPush(): Promise<void> {
    await this.runSerialized(() => this.updateWakeState(clearSilentDebounce));
  }

  private async updateWakeState(update: (state: PushWakeState) => PushWakeState): Promise<void> {
    const { storage } = this.edges;
    const stored = await storage.get<unknown>(StorageKey.PushWake);
    if (stored !== undefined) await storage.put(StorageKey.PushWake, update(parseStoredPushWake(stored)));
  }

  private dispatchInBackground(input: WakeDispatchInput): void {
    const task = this.dispatch(input).catch(() => { console.warn("Wake push dispatch failed"); });
    if (typeof this.ctx.waitUntil === "function") this.ctx.waitUntil(task);
  }

  async sendAlert(requestId: string): Promise<void> {
    const { apns, gateway, hasPhoneSockets, findPhoneId } = this.edges;
    if (hasPhoneSockets() || apns === null || !gateway.isAwaitingWake(requestId)) return;
    const phoneId = await findPhoneId();
    if (phoneId === null) return;
    await this.dispatch({ apns, phoneId, wakeId: requestId, kind: WakeKind.Alert, stillWaiting: () => this.isRequestWaiting(requestId) });
  }

  async wakeSilently(wakeId: string): Promise<void> {
    const { apns, hasPhoneSockets, findPhoneId } = this.edges;
    if (hasPhoneSockets() || apns === null) return;
    const phoneId = await findPhoneId();
    if (phoneId === null) return;
    this.dispatchInBackground({ apns, phoneId, wakeId, kind: WakeKind.Background, stillWaiting: () => !hasPhoneSockets() });
  }

  async openGatewaySocket(id: string, purpose: GatewayPurpose): Promise<Response> {
    const { storage, apns, gateway, hasPhoneSockets, findPhoneId } = this.edges;
    if (hasPhoneSockets() || apns === null) return gateway.accept(id, purpose);
    const token = parsePushTokenRegistration(await storage.get<unknown>(StorageKey.PushToken));
    const phoneId = token === null ? null : await findPhoneId();
    if (hasPhoneSockets() || token === null || phoneId === null) return gateway.accept(id, purpose);
    const res = gateway.acceptAwaitingWake(id, purpose);
    this.dispatchInBackground({ apns, phoneId, wakeId: id, kind: WakeKind.Background, stillWaiting: () => this.isRequestWaiting(id) });
    return res;
  }

  private isRequestWaiting(requestId: string): boolean {
    return !this.edges.hasPhoneSockets() && this.edges.gateway.isAwaitingWake(requestId);
  }

  private async dispatch(input: WakeDispatchInput): Promise<void> {
    const { storage, gateway, nowMs } = this.edges;
    const claim = await this.runSerialized(async () => {
      if (!input.stillWaiting()) return null;
      const token = parsePushTokenRegistration(await storage.get<unknown>(StorageKey.PushToken));
      if (token === null) return null;
      const wakeState = parseStoredPushWake(await storage.get<unknown>(StorageKey.PushWake));
      const now = nowMs();
      if (!input.stillWaiting()) return null;
      const decision = decideWakePush(wakeState, input.kind, now);
      gateway.recordWakePush(input.wakeId, input.kind, buildWakePushRecord(OUTCOME_BY_DECISION[decision], now));
      if (decision === WakePushDecision.Limited && input.kind === WakeKind.Background) gateway.refuseAwaitingWake(input.wakeId);
      if (decision !== WakePushDecision.Send) return null;
      await storage.put(StorageKey.PushWake, recordWakePushSent(wakeState, input.kind, now));
      return { ...token, sentAtMs: now };
    });
    if (claim === null) return;
    const result = await input.apns.send({
      deviceToken: claim.apnsToken,
      apnsEnv: claim.apnsEnv,
      wakeId: input.wakeId,
      wakeKind: input.kind,
      phoneId: input.phoneId,
      sentAtMs: claim.sentAtMs,
    });
    gateway.recordWakePush(input.wakeId, input.kind, toAnsweredWakePush(result, claim.sentAtMs));
    if (result.kind === "throttled") {
      await this.runSerialized(() => this.updateWakeState((state) => recordApnsThrottled(state, nowMs())));
      if (input.kind === WakeKind.Background) gateway.refuseAllAwaitingWake();
      return;
    }
    if (result.kind !== "invalid-token") return;
    const isClaimRetired = await this.runSerialized(async () => {
      const current = parsePushTokenRegistration(await storage.get<unknown>(StorageKey.PushToken));
      if (current !== null && (current.apnsToken !== claim.apnsToken || current.apnsEnv !== claim.apnsEnv)) return false;
      await storage.delete([StorageKey.PushToken, StorageKey.PushWake]);
      return true;
    });
    if (isClaimRetired) gateway.closeAllAwaitingWake(GatewayClose.PhoneOffline, "offline");
  }
}
