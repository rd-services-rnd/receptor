import { type ApnsSender, type ApnsSendResult, createApnsSender, parseApnsConfig } from "./apns.ts";
import { getSharedApnsToken } from "./shared-apns-token.ts";
import type { Env } from "../env.ts";
import { GatewayClose, GatewayPurpose } from "../gateway/gateway-frame.ts";
import type { GatewaySockets } from "../gateway/gateway-sockets.ts";
import {
  ACTIVITY_GRACE_MS, type ActivityTokenRegistration, parseActivityTokenRegistration, parsePushTokenRegistration,
  type PushTokenRegistration, SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind,
} from "./push-token.ts";
import {
  ACTIVITY_STARTS_PER_HOUR, APNS_BACK_OFF_MS, clearSilentDebounce, decideWakePush, parseActivityLimit,
  parseStoredPushWake, type PushWakeState, recordApnsThrottled, recordWakePushSent, WakePushDecision,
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
  kind: WakeKind.Background | WakeKind.Alert;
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
  saveDeviceToken(storage: DurableObjectStorage, token: PushTokenRegistration): Promise<void> {
    storage.kv.put(StorageKey.PushToken, token);
    return this.allowNextSilentPush(storage);
  }

  canWake(storage: DurableObjectStorage): boolean {
    return !!parsePushTokenRegistration(storage.kv.get(StorageKey.PushToken)) ||
      !!parseActivityTokenRegistration(storage.kv.get(StorageKey.ActivityToken));
  }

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

  async wakeSilently(params: WakeEdges & { requestId: string }): Promise<void> {
    const { apns, storage, gateway, nowMs, requestId, hasPhoneSockets } = params;
    if (hasPhoneSockets() || apns === null) return;
    const phoneId = await params.findPhoneId();
    if (phoneId === null) return;
    this.dispatchInBackground({ storage, apns, gateway, phoneId, requestId, nowMs, kind: WakeKind.Background, stillWaiting: () => !hasPhoneSockets() });
  }

  async sendAlert(params: WakeEdges & { requestId: string }): Promise<void> {
    if (params.hasPhoneSockets() || params.apns === null || !params.gateway.isAwaitingWake(params.requestId)) return;
    const phoneId = await params.findPhoneId();
    if (phoneId === null) return;
    const request = params.gateway.findWaitingRequest(params.requestId);
    if (!request || params.hasPhoneSockets()) return;
    const pushes = request.wakePushes;
    if (pushes.alert) return;
    const input: WakeDispatchInput = {
      storage: params.storage, apns: params.apns, gateway: params.gateway, phoneId, requestId: params.requestId,
      kind: WakeKind.Alert, nowMs: params.nowMs,
      stillWaiting: () => !params.hasPhoneSockets() && params.gateway.isAwaitingWake(params.requestId),
    };
    const now = params.nowMs();
    if (pushes.liveactivity?.outcome === WakePushOutcome.AlreadySent && now >= request.activityDeadlineMs) {
      const deadlineMs = request.startedAtMs + WAKE_TIMEOUT_MS;
      if (now >= deadlineMs || params.gateway.findWaitingActivity(now)) return;
      const start = this.findStart(params.storage, now);
      if (start) this.launchActivity(input, start, now, params.hasPhoneSockets, deadlineMs);
      else this.dispatchInBackground({ ...input, kind: WakeKind.Background });
      return;
    }
    if (pushes.liveactivity) {
      const alertAtMs = pushes.background ? pushes.background.atMs + SILENT_GRACE_MS : pushes.liveactivity.atMs + ACTIVITY_GRACE_MS;
      const remaining = alertAtMs - params.nowMs();
      if (remaining > 0) {
        await new Promise(resolve => setTimeout(resolve, remaining));
        return this.sendAlert(params);
      }
    }
    await this.dispatch(input);
  }

  private findStart(storage: DurableObjectStorage, now: number) {
    const token = parseActivityTokenRegistration(storage.kv.get(StorageKey.ActivityToken));
    if (!token) return null;
    const limit = parseActivityLimit(storage.kv.get(StorageKey.ActivityLimit), now);
    if (limit.blockedUntilMs > now || limit.starts.length >= ACTIVITY_STARTS_PER_HOUR) return null;
    return { token, limit };
  }

  async openGatewaySocket(params: WakeEdges & { id: string; purpose: GatewayPurpose }): Promise<Response> {
    if (params.hasPhoneSockets() || params.apns === null) return params.gateway.accept(params.id, params.purpose);
    const phoneId = await params.findPhoneId();
    const { gateway, storage, id, purpose, nowMs, apns } = params;
    if (params.hasPhoneSockets() || phoneId === null) return gateway.accept(id, purpose);
    const now = nowMs();
    const shared = purpose === GatewayPurpose.FileLink ? null : gateway.findWaitingActivity(now);
    const start = shared || purpose === GatewayPurpose.FileLink ? null : this.findStart(storage, now);
    if (!shared && !start && !parsePushTokenRegistration(storage.kv.get(StorageKey.PushToken))) {
      return gateway.accept(id, purpose);
    }
    const res = gateway.acceptAwaitingWake(id, purpose);
    const input: WakeDispatchInput = {
      storage, apns, gateway, phoneId, requestId: id, nowMs, kind: WakeKind.Background,
      stillWaiting: () => !params.hasPhoneSockets() && gateway.isAwaitingWake(id),
    };
    if (shared) {
      gateway.recordWakePush(id, WakeKind.LiveActivity, buildWakePushRecord(WakePushOutcome.AlreadySent, shared.sentAtMs), shared.deadlineMs);
    } else if (start) {
      this.launchActivity(input, start, now, params.hasPhoneSockets, now + WAKE_TIMEOUT_MS);
    } else this.dispatchInBackground(input);
    return res;
  }

  private launchActivity(input: WakeDispatchInput, { token, limit }: { token: ActivityTokenRegistration; limit: ReturnType<typeof parseActivityLimit> },
    now: number, hasPhoneSockets: () => boolean, deadlineMs: number): void {
    input.storage.kv.put(StorageKey.ActivityLimit, { ...limit, starts: [...limit.starts, now] });
    input.gateway.recordWakePush(input.requestId, WakeKind.LiveActivity, buildWakePushRecord(WakePushOutcome.Sent, now), deadlineMs);
    const sending = this.startActivity(input, token, now, hasPhoneSockets, deadlineMs).catch(() => { console.warn("Wake activity dispatch failed"); });
    this.ctx.waitUntil?.(sending);
  }

  private async startActivity(input: WakeDispatchInput, token: ActivityTokenRegistration, sentAtMs: number,
    hasPhoneSockets: () => boolean, deadlineMs: number): Promise<void> {
    const { apns, gateway, storage, nowMs, phoneId } = input;
    const result = await apns.send({
      deviceToken: token.activityToken, apnsEnv: token.apnsEnv, wakeId: input.requestId,
      wakeKind: WakeKind.LiveActivity, phoneId, sentAtMs, deadlineMs,
    }).catch((): ApnsSendResult => {
      console.warn("Wake activity send failed");
      return { kind: "failed", status: null, reason: null };
    });
    gateway.recordWakePush(input.requestId, WakeKind.LiveActivity, toAnsweredWakePush(result, sentAtMs));
    if (result.kind === "sent" || storage.kv.get(StorageKey.Retired)) return;
    if (result.kind === "throttled") {
      const limit = parseActivityLimit(storage.kv.get(StorageKey.ActivityLimit), nowMs());
      storage.kv.put(StorageKey.ActivityLimit, { ...limit, blockedUntilMs: nowMs() + APNS_BACK_OFF_MS });
    }
    const silent = result.kind === "invalid-token";
    if (silent) {
      const current = parseActivityTokenRegistration(storage.kv.get(StorageKey.ActivityToken));
      if (current?.activityToken === token.activityToken && current.apnsEnv === token.apnsEnv && current.bundleId === token.bundleId) {
        storage.kv.delete(StorageKey.ActivityToken);
      }
    }
    const waiting = gateway.findWaitingActivity(nowMs());
    if (!waiting || waiting.sentAtMs !== sentAtMs) return;
    const requestId = gateway.isAwaitingWake(input.requestId) ? input.requestId : waiting.id;
    if (hasPhoneSockets() || gateway.findWaitingPushes(requestId)?.alert) return;
    await this.dispatch({ ...input, requestId, kind: silent ? WakeKind.Background : WakeKind.Alert,
      stillWaiting: () => !hasPhoneSockets() && gateway.isAwaitingWake(requestId) });
  }

  private async dispatch(input: WakeDispatchInput): Promise<void> {
    const claim = await this.runSerialized(async () => {
      if (!input.stillWaiting()) return null;
      const token = parsePushTokenRegistration(await input.storage.get<unknown>(StorageKey.PushToken));
      if (token === null) return null;
      const wakeState = parseStoredPushWake(await input.storage.get<unknown>(StorageKey.PushWake));
      const now = input.nowMs();
      if (!input.stillWaiting() || (input.kind === WakeKind.Alert && input.gateway.findWaitingPushes(input.requestId)?.alert)) return null;
      const decision = decideWakePush(wakeState, input.kind, now);
      input.gateway.recordWakePush(input.requestId, input.kind, buildWakePushRecord(OUTCOME_BY_DECISION[decision], now));
      if (decision === WakePushDecision.Limited && input.kind === WakeKind.Background) input.gateway.refuseAwaitingWake(input.requestId);
      if (decision !== WakePushDecision.Send) return null;
      await input.storage.put(StorageKey.PushWake, recordWakePushSent(wakeState, input.kind, now));
      return { ...token, sentAtMs: now };
    });
    if (claim === null || !input.stillWaiting()) return;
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
