import { type ApnsSender, type ApnsPushRequest, type ApnsSendResult, createApnsSender, parseApnsConfig } from "./apns.ts";
import { getSharedApnsToken } from "./shared-apns-token.ts";
import type { Env } from "../env.ts";
import { GatewayClose, GatewayPurpose } from "../gateway/gateway-frame.ts";
import type { GatewaySockets } from "../gateway/gateway-sockets.ts";
import {
  ACTIVITY_GRACE_MS, type ActivityTokenRegistration, parseActivityTokenRegistration, parsePushTokenRegistration,
  type PushTokenRegistration, SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind,
} from "./push-token.ts";
import {
  ACTIVITY_STARTS_PER_HOUR, APNS_BACK_OFF_MS, CARD_STARTS_PER_HOUR, clearSilentDebounce, decideWakePush, parseActivityLimit,
  parseStoredPushWake, type PushWakeState, recordApnsThrottled, recordWakePushSent, WakePushDecision,
} from "./wake-limit.ts";
import { AWAITED_MS, takeAwaitedApp } from "./awaited-app.ts";
import { REQUEST_ID_BYTES } from "../gateway/gateway-binary.ts";
import { randomHex } from "../shared/logic.ts";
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
  requestId: string;
  kind: WakeKind.Background | WakeKind.Alert;
  stillWaiting: () => boolean;
}

interface StartPush extends Pick<ApnsPushRequest, "phoneId" | "sentAtMs" | "deadlineMs" | "readyApp"> {
  apns: ApnsSender;
  requestId: string;
}

interface ActivityStart {
  token: ActivityTokenRegistration;
  limit: ReturnType<typeof parseActivityLimit>;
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

  saveDeviceToken(token: PushTokenRegistration): Promise<void> {
    this.edges.storage.kv.put(StorageKey.PushToken, token);
    return this.allowNextSilentPush();
  }

  canWake(): boolean {
    const { apns, storage } = this.edges;
    return apns !== null && (!!parsePushTokenRegistration(storage.kv.get(StorageKey.PushToken)) ||
      !!parseActivityTokenRegistration(storage.kv.get(StorageKey.ActivityToken)));
  }

  private runSerialized<T>(fn: () => Promise<T>): Promise<T> {
    const next = this.chain.then(fn, fn);
    this.chain = next.then(() => {}, () => {});
    return next;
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

  async tellAppReady(ref: string): Promise<void> {
    const { apns, storage, gateway, hasPhoneSockets, findPhoneId, nowMs } = this.edges;
    if (apns === null) return;
    const phoneId = await findPhoneId();
    const app = takeAwaitedApp(storage, ref, nowMs());
    const isConnected = hasPhoneSockets();
    if (phoneId === null || (isConnected && !app?.isCardNeeded)) return;
    const requestId = randomHex(REQUEST_ID_BYTES);
    const silent: WakeDispatchInput = { apns, phoneId, requestId, kind: WakeKind.Background, stillWaiting: () => !hasPhoneSockets() };
    const sentAtMs = nowMs();
    const start = app && !gateway.findWaitingActivity(sentAtMs) ? this.findStart(sentAtMs, CARD_STARTS_PER_HOUR) : null;
    if (!app || !start) return this.dispatchInBackground(silent);
    this.countStart(start, sentAtMs);
    const sending = this.sendStart(start.token, { apns, phoneId, requestId, sentAtMs, deadlineMs: sentAtMs + AWAITED_MS, readyApp: app.name })
      .then((result) => result.kind === "sent" ? undefined : this.dispatch(silent));
    this.ctx.waitUntil?.(sending.catch(() => { console.warn("Ready card dispatch failed"); }));
  }

  async sendAlert(requestId: string): Promise<void> {
    const { apns, gateway, hasPhoneSockets, findPhoneId, nowMs } = this.edges;
    if (hasPhoneSockets() || apns === null || !gateway.isAwaitingWake(requestId)) return;
    const phoneId = await findPhoneId();
    if (phoneId === null) return;
    const request = gateway.findWaitingRequest(requestId);
    if (!request || hasPhoneSockets()) return;
    const pushes = request.wakePushes;
    if (pushes.alert) return;
    const input: WakeDispatchInput = { apns, phoneId, requestId, kind: WakeKind.Alert, stillWaiting: () => this.isRequestWaiting(requestId) };
    const now = nowMs();
    if (pushes.liveactivity?.outcome === WakePushOutcome.AlreadySent && now >= request.activityDeadlineMs) {
      const deadlineMs = request.startedAtMs + WAKE_TIMEOUT_MS;
      if (now >= deadlineMs || gateway.findWaitingActivity(now)) return;
      const start = this.findStart(now);
      if (start) this.launchActivity(input, start, now, deadlineMs);
      else this.dispatchInBackground({ ...input, kind: WakeKind.Background });
      return;
    }
    if (pushes.liveactivity) {
      const alertAtMs = pushes.background ? pushes.background.atMs + SILENT_GRACE_MS : pushes.liveactivity.atMs + ACTIVITY_GRACE_MS;
      const remaining = alertAtMs - nowMs();
      if (remaining > 0) {
        await new Promise(resolve => setTimeout(resolve, remaining));
        return this.sendAlert(requestId);
      }
    }
    await this.dispatch(input);
  }

  private isRequestWaiting(requestId: string): boolean {
    return !this.edges.hasPhoneSockets() && this.edges.gateway.isAwaitingWake(requestId);
  }

  private findStart(now: number, startsAllowed = ACTIVITY_STARTS_PER_HOUR): ActivityStart | null {
    const { storage } = this.edges;
    const token = parseActivityTokenRegistration(storage.kv.get(StorageKey.ActivityToken));
    if (!token) return null;
    const limit = parseActivityLimit(storage.kv.get(StorageKey.ActivityLimit), now);
    if (limit.blockedUntilMs > now || limit.starts.length >= startsAllowed) return null;
    return { token, limit };
  }

  private countStart({ limit }: ActivityStart, atMs: number): void {
    this.edges.storage.kv.put(StorageKey.ActivityLimit, { ...limit, starts: [...limit.starts, atMs] });
  }

  async openGatewaySocket(id: string, purpose: GatewayPurpose): Promise<Response> {
    const { apns, storage, gateway, hasPhoneSockets, findPhoneId, nowMs } = this.edges;
    if (hasPhoneSockets() || apns === null) return gateway.accept(id, purpose);
    const phoneId = await findPhoneId();
    if (hasPhoneSockets() || phoneId === null) return gateway.accept(id, purpose);
    const now = nowMs();
    const shared = purpose === GatewayPurpose.FileLink ? null : gateway.findWaitingActivity(now);
    const start = shared || purpose === GatewayPurpose.FileLink ? null : this.findStart(now);
    if (!shared && !start && !parsePushTokenRegistration(storage.kv.get(StorageKey.PushToken))) {
      return gateway.accept(id, purpose);
    }
    const res = gateway.acceptAwaitingWake(id, purpose);
    const input: WakeDispatchInput = { apns, phoneId, requestId: id, kind: WakeKind.Background, stillWaiting: () => this.isRequestWaiting(id) };
    if (shared) {
      gateway.recordWakePush(id, WakeKind.LiveActivity, buildWakePushRecord(WakePushOutcome.AlreadySent, shared.sentAtMs), shared.deadlineMs);
    } else if (start) {
      this.launchActivity(input, start, now, now + WAKE_TIMEOUT_MS);
    } else this.dispatchInBackground(input);
    return res;
  }

  private launchActivity(input: WakeDispatchInput, start: ActivityStart, now: number, deadlineMs: number): void {
    this.countStart(start, now);
    this.edges.gateway.recordWakePush(input.requestId, WakeKind.LiveActivity, buildWakePushRecord(WakePushOutcome.Sent, now), deadlineMs);
    const sending = this.startActivity(input, start.token, now, deadlineMs).catch(() => { console.warn("Wake activity dispatch failed"); });
    this.ctx.waitUntil?.(sending);
  }

  private async sendStart(token: ActivityTokenRegistration, push: StartPush): Promise<ApnsSendResult> {
    const { storage, nowMs } = this.edges;
    const { apns, requestId, ...content } = push;
    const result = await apns.send({ ...content, deviceToken: token.activityToken, apnsEnv: token.apnsEnv, wakeId: requestId, wakeKind: WakeKind.LiveActivity })
      .catch((): ApnsSendResult => {
        console.warn("Wake activity send failed");
        return { kind: "failed", status: null, reason: null };
      });
    if (storage.kv.get(StorageKey.Retired)) return result;
    if (result.kind === "throttled") {
      const limit = parseActivityLimit(storage.kv.get(StorageKey.ActivityLimit), nowMs());
      storage.kv.put(StorageKey.ActivityLimit, { ...limit, blockedUntilMs: nowMs() + APNS_BACK_OFF_MS });
    }
    if (result.kind === "invalid-token") {
      const current = parseActivityTokenRegistration(storage.kv.get(StorageKey.ActivityToken));
      if (current?.activityToken === token.activityToken && current.apnsEnv === token.apnsEnv && current.bundleId === token.bundleId) {
        storage.kv.delete(StorageKey.ActivityToken);
      }
    }
    return result;
  }

  private async startActivity(input: WakeDispatchInput, token: ActivityTokenRegistration, sentAtMs: number, deadlineMs: number): Promise<void> {
    const { gateway, storage, nowMs, hasPhoneSockets } = this.edges;
    const { apns, phoneId, requestId: startedFor } = input;
    const result = await this.sendStart(token, { apns, phoneId, requestId: startedFor, sentAtMs, deadlineMs });
    gateway.recordWakePush(startedFor, WakeKind.LiveActivity, toAnsweredWakePush(result, sentAtMs));
    if (result.kind === "sent" || storage.kv.get(StorageKey.Retired)) return;
    const waiting = gateway.findWaitingActivity(nowMs());
    if (!waiting || waiting.sentAtMs !== sentAtMs) return;
    const requestId = gateway.isAwaitingWake(startedFor) ? startedFor : waiting.id;
    if (hasPhoneSockets() || gateway.findWaitingPushes(requestId)?.alert) return;
    const kind = result.kind === "invalid-token" ? WakeKind.Background : WakeKind.Alert;
    await this.dispatch({ ...input, requestId, kind, stillWaiting: () => this.isRequestWaiting(requestId) });
  }

  private async dispatch(input: WakeDispatchInput): Promise<void> {
    const { storage, gateway, nowMs } = this.edges;
    const claim = await this.runSerialized(async () => {
      if (!input.stillWaiting()) return null;
      const token = parsePushTokenRegistration(await storage.get<unknown>(StorageKey.PushToken));
      if (token === null) return null;
      const wakeState = parseStoredPushWake(await storage.get<unknown>(StorageKey.PushWake));
      const now = nowMs();
      if (!input.stillWaiting() || (input.kind === WakeKind.Alert && gateway.findWaitingPushes(input.requestId)?.alert)) return null;
      const decision = decideWakePush(wakeState, input.kind, now);
      gateway.recordWakePush(input.requestId, input.kind, buildWakePushRecord(OUTCOME_BY_DECISION[decision], now));
      if (decision === WakePushDecision.Limited && input.kind === WakeKind.Background) gateway.refuseAwaitingWake(input.requestId);
      if (decision !== WakePushDecision.Send) return null;
      await storage.put(StorageKey.PushWake, recordWakePushSent(wakeState, input.kind, now));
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
    gateway.recordWakePush(input.requestId, input.kind, toAnsweredWakePush(result, claim.sentAtMs));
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
