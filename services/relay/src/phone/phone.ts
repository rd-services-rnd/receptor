import { PhoneResult } from "../api/owner-api.ts";
import { canCollectDisconnect, findDisconnect, retireOwnedPhone } from "./retired-disconnect.ts";
import type { EndingKind } from "../sets/set-endings.ts";
import { ConnectionCheck } from "./connection-check.ts";
import { PendingRevocations } from "./pending-revocations.ts";
import { PhoneAnswerCheck } from "./phone-answer-check.ts";
import { PhoneSockets, SocketClose } from "./phone-sockets.ts";
import { PhoneBilling } from "./phone-billing.ts";
import { ConnectionLog } from "./connection-log.ts";
import { CallEnd, type ConnectionRecord, PhoneSocketEnd, toCallEnd } from "./connection-records.ts";
import { expireAndRearm } from "./phone-alarm.ts";
import { RelayRefusalStore } from "./relay-refusal-store.ts";
import { APPROVAL_HEADER, APPROVAL_SOCKET } from "../approval/approval-reason.ts";
import { SET_SOCKET, SET_VERSION, supportsSets } from "../sets/set-phone.ts";
import { StorageKey } from "../storage/storage-key.ts";
import { findStoredAuthTime, findStoredPhoneId, hasStoredAuth, matchesStoredAuth } from "../storage/stored-auth.ts";
import { DurableObject } from "cloudflare:workers";
import type { Env } from "../env.ts";
import { CONNECTION_ENDED, buildOwnerFrame, buildRouteFrame, GATEWAY_ACCOUNT_PARAM, GATEWAY_POLL_PARAM, GATEWAY_PURPOSE_PARAM, GATEWAY_SOCKET_PATH, GatewayPurpose, parseGatewayReply, parseRequestId } from "../gateway/gateway-frame.ts";
import { buildRoutedValue, isGatewayConfigured } from "../gateway/gateway-route.ts";
import { NOT_LINKED } from "../gateway/retry-reply.ts";
import { decideRequestAdmission, parsePurpose } from "./request-admission.ts";
import { GatewaySockets } from "../gateway/gateway-sockets.ts";
import { findAccountEmail } from "../owner/account-email.ts";
import type { IssuedLinkCode } from "../owner/link-codes.ts";
import { LINK_CODES_NAME } from "../owner/link-code.ts";
import { NarrowKind, type NarrowSeq, toNextNarrowSeq } from "../owner/narrow-command.ts";
import { REQUEST_ID_BYTES } from "../gateway/gateway-binary.ts";
import { ID_RE, parseBearer, randomHex, sha256Hex } from "../shared/logic.ts";
import { parseDeviceName, buildPhoneSeen, buildPhoneStatus, type EnrolledPhone, parseStoredPhoneSeen, type PhoneStatus, RelayRefusalKind } from "./phone-status.ts";
import type { ApnsSender } from "./apns.ts";
import { PhoneWakeQueue, resolveApnsSender } from "./phone-wake.ts";
import { type ActivityTokenRegistration, type PushTokenRegistration } from "./push-token.ts";

interface Auth {
  secretHash: string;
  created: number;
}

export type OwnerLinkResult = { kind: "linked"; previous: string | null } | { kind: "unknown" };

export class PhoneDO extends DurableObject<Env> {
  private readonly sockets: PhoneSockets;
  private readonly revokes: PendingRevocations;
  private readonly gateway: GatewaySockets;
  private readonly wakeQueue: PhoneWakeQueue;
  private readonly answerCheck: PhoneAnswerCheck;
  private readonly apns: ApnsSender | null;
  private readonly billing: PhoneBilling;
  private readonly log: ConnectionLog;
  private readonly refusals: RelayRefusalStore;
  private readonly check: ConnectionCheck;

  constructor(ctx: DurableObjectState, env: Env, private readonly nowMs: () => number = Date.now, apnsSender?: ApnsSender) {
    super(ctx, env);
    this.revokes = new PendingRevocations(ctx.storage, env, () => this.issueNarrowSeq(this.nowMs()));
    this.log = new ConnectionLog(ctx.storage, nowMs, env.CALL_TOTALS);
    this.refusals = new RelayRefusalStore(ctx.storage);
    this.check = new ConnectionCheck(ctx.storage, env, nowMs);
    this.sockets = new PhoneSockets(ctx, (ws) => this.revokes.stop(ws), (...ended) => this.log.recordSocketEnd(...ended));
    this.gateway = new GatewaySockets(ctx, (text, purpose, approval) => this.sockets.sendGateway(text, purpose, approval), nowMs, {
      findPhoneSocketOpenedAtMs: () => this.sockets.findOpenedAtMs(), recordCall: (call) => this.log.recordCall(call),
    });
    this.billing = new PhoneBilling({
      findOwner: () => this.findOwner(), getOwnerStub: (accountId) => this.getOwnerStub(accountId), sendToPhone: (line) => this.sockets.send(line), cutOverLimit: (requestId) => this.gateway.cutOverLimit(requestId), nowMs,
      recordUnsentCall: (...call) => this.log.recordUnsentCall(...call),
    });
    this.wakeQueue = new PhoneWakeQueue(ctx);
    this.answerCheck = new PhoneAnswerCheck((frame) => this.sockets.send(frame, this.sockets.listOpen()));
    this.apns = resolveApnsSender(env, nowMs, apnsSender);
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async init(id: string, secretHash: string): Promise<boolean> {
    if (await this.ctx.storage.get(StorageKey.Id) || await this.ctx.storage.get(StorageKey.Retired)) return false;
    await this.ctx.storage.put({ [StorageKey.Id]: id, [StorageKey.Auth]: { secretHash, created: Date.now() } satisfies Auth });
    return true;
  }

  async deletePhone(secret: string): Promise<boolean> {
    if (!await this.isEnrolled(secret)) return false;
    const owner = await this.findOwner();
    this.sockets.closeAll(SocketClose.Deleted, "deleted");
    const ended = this.gateway.closeAllForDeletedPhone();
    if (owner !== null) this.ctx.waitUntil(this.billing.billReleasedOwner(owner, ended));
    await this.unlinkOwner(owner);
    await this.retire();
    return true;
  }

  async savePushToken(secret: string, token: PushTokenRegistration | ActivityTokenRegistration): Promise<boolean> {
    if (!await this.isEnrolled(secret) || this.ctx.storage.kv.get(StorageKey.Retired)) return false;
    if ("activityToken" in token) this.ctx.storage.kv.put(StorageKey.ActivityToken, token);
    else await this.wakeQueue.saveDeviceToken(this.ctx.storage, token);
    return true;
  }

  async clearPushToken(secret: string, activity = false): Promise<boolean> {
    if (!await this.isEnrolled(secret)) return false;
    await this.ctx.storage.delete(activity ? [StorageKey.ActivityToken] : [StorageKey.PushToken, StorageKey.PushWake]);
    return true;
  }

  sendWakeAlert(requestId: string): Promise<void> {
    return this.wakeQueue.sendAlert({ ...this.buildWakeEdges(), requestId });
  }

  private buildWakeEdges() {
    return {
      storage: this.ctx.storage, apns: this.apns, gateway: this.gateway, nowMs: this.nowMs,
      hasPhoneSockets: () => this.sockets.hasOpen(), findPhoneId: () => findStoredPhoneId(this.ctx.storage),
    };
  }

  async isEnrolled(secret: string | undefined): Promise<boolean> {
    if (!secret) return false;
    const hash = await sha256Hex(secret);
    return matchesStoredAuth(this.ctx.storage.kv.get(StorageKey.Auth), hash);
  }

  async findEnrolled(secret: string): Promise<EnrolledPhone | null> {
    if (!await this.isEnrolled(secret)) return null;
    const platform = parseStoredPhoneSeen(this.ctx.storage.kv.get(StorageKey.Seen))?.platform;
    return { accountId: await this.findOwner(), addedAtMs: findStoredAuthTime(this.ctx.storage.kv.get(StorageKey.Auth)), ...(platform && { platform }) };
  }

  async createLinkCode(secret: string): Promise<IssuedLinkCode | null> {
    const enrolled = await this.isEnrolled(secret);
    const me = await findStoredPhoneId(this.ctx.storage);
    if (!enrolled || me === null) return null;
    return this.env.LINK_CODES.get(this.env.LINK_CODES.idFromName(LINK_CODES_NAME)).createCode(me);
  }

  private async findOwner(): Promise<string | null> {
    const owner = await this.ctx.storage.get<unknown>(StorageKey.Owner);
    return typeof owner === "string" ? owner : null;
  }

  private async unlinkOwner(owner: string | null): Promise<void> {
    const me = await findStoredPhoneId(this.ctx.storage);
    if (owner !== null && me !== null) await this.getOwnerStub(owner).removePhone(me);
  }

  async linkOwner(accountId: string): Promise<OwnerLinkResult> {
    if (!hasStoredAuth(await this.ctx.storage.get(StorageKey.Auth))) return { kind: "unknown" };
    const previous = await this.findOwner();
    if (previous !== accountId) await this.endAccess(previous);
    await this.ctx.storage.put(StorageKey.Owner, accountId);
    await this.ctx.storage.delete([StorageKey.ReplacedBy]);
    await this.sendOwnerLink(this.sockets.listAll());
    return { kind: "linked", previous };
  }

  async releaseOwnerToReplacement(accountId: string, replacementId: string): Promise<boolean> {
    return this.releaseOwner(accountId, replacementId);
  }

  async savePickerChoice(accountId: string, name: string, hidden: boolean): Promise<boolean> {
    if (await this.findOwner() !== accountId || parseDeviceName(name) !== name) return false;
    await this.ctx.storage.put(StorageKey.Picker, { name, hidden });
    return true;
  }

  async releaseRevokedOwner(accountId: string, deleted = false) {
    if (deleted) {
      if (!await retireOwnedPhone(this.ctx.storage, accountId, this.nowMs())) return;
      this.gateway.closeAllForDeletedPhone();
      const [socket] = this.sockets.listAll();
      if (socket && findDisconnect(this.ctx.storage)) await this.revokes.resume(socket);
      else this.sockets.closeAll(SocketClose.Deleted, "deleted");
      return;
    }
    if (!await this.releaseOwner(accountId)) return;
    const [socket] = this.sockets.listAll();
    if (socket) await this.revokes.resume(socket);
  }

  async releaseOwner(accountId: string, replacementId?: string): Promise<boolean> {
    if (await this.findOwner() !== accountId) return false;
    await this.endAccess(accountId);
    if (replacementId) await this.ctx.storage.put(StorageKey.ReplacedBy, replacementId);
    await this.sendOwnerLink(this.sockets.listAll());
    return true;
  }

  private async endAccess(owner: string | null): Promise<void> {
    const ended = this.gateway.cancelAllForReleasedPhone();
    if (owner !== null) this.ctx.waitUntil(this.billing.billReleasedOwner(owner, ended));
    await this.ctx.storage.delete([StorageKey.Owner, StorageKey.Picker, StorageKey.ConnectionRecords, StorageKey.RelayRefusals, StorageKey.ActivityToken]);
  }

  async restoreOwnerReleasedTo(accountId: string, replacementId: string): Promise<void> {
    if (await this.findOwner() !== null || await this.findReplacement() !== replacementId) return;
    await this.ctx.storage.put(StorageKey.Owner, accountId);
    await this.ctx.storage.delete([StorageKey.ReplacedBy]);
    await this.sendOwnerLink(this.sockets.listAll());
  }

  async findReplacement(): Promise<string | null> {
    const replacement = await this.ctx.storage.get<unknown>(StorageKey.ReplacedBy);
    return typeof replacement === "string" && ID_RE.test(replacement) ? replacement : null;
  }

  async saveEarlierInstallRefusal(): Promise<boolean> {
    if (await this.findOwner() === null) return false;
    await this.saveRelayRefusal(RelayRefusalKind.EarlierInstall);
    return true;
  }

  private getOwnerStub(accountId: string) {
    return this.env.OWNER.get(this.env.OWNER.idFromName(accountId));
  }

  queueEnding(ref: string, kind: EndingKind): boolean {
    if (this.ctx.storage.kv.get(StorageKey.Id) === undefined) return false;
    return this.revokes.queue(ref, this.sockets.listAll().at(-1), kind === NarrowKind.SignOut);
  }

  async queueOwnerEnding(accountId: string, ref: string, kind: EndingKind): Promise<boolean> {
    return await this.findOwner() === accountId && this.queueEnding(ref, kind);
  }

  async waitForEnding(ref: string, kind: EndingKind): Promise<PhoneResult> {
    return this.sockets.hasOpen() ? this.revokes.waitForResult(ref, kind === NarrowKind.SignOut) : PhoneResult.Offline;
  }

  async issueNarrowSeq(nowMs: number): Promise<NarrowSeq> {
    const next = toNextNarrowSeq(await this.ctx.storage.get<unknown>(StorageKey.NarrowSeq), nowMs);
    if (next.kind === "exhausted") {
      console.warn("Narrow sequence exhausted");
      return next;
    }
    await this.ctx.storage.put(StorageKey.NarrowSeq, next.seq);
    return next;
  }

  async alarm() {
    if (this.check.isDue()) await this.askForConnections();
    if (!await expireAndRearm(this.ctx.storage, this.log, this.nowMs())) return;
    this.revokes.reset();
    this.sockets.closeAll(SocketClose.Deleted, "deleted");
  }

  async retire(): Promise<void> {
    this.revokes.reset();
    await this.ctx.storage.deleteAll();
    await this.ctx.storage.put(StorageKey.Retired, true);
  }

  async fetch(req: Request): Promise<Response> {
    if (req.headers.get("Upgrade")?.toLowerCase() !== "websocket") return new Response("Expected a WebSocket", { status: 426 });
    const url = new URL(req.url);
    if (url.pathname === GATEWAY_SOCKET_PATH) return this.acceptGatewayRequest(url);
    const secret = parseBearer(req.headers.get("Authorization"))?.secret;
    if (this.ctx.storage.kv.get(StorageKey.Retired)) {
      if (!secret || !canCollectDisconnect(this.ctx.storage, await sha256Hex(secret), this.nowMs())) return new Response("Unknown phone", { status: 401 });
      this.sockets.closeAll(SocketClose.Replaced, PhoneSocketEnd.Replaced);
      const pair = new WebSocketPair();
      this.ctx.acceptWebSocket(pair[1], ["phone"]);
      this.sockets.markOpened(pair[1], this.nowMs());
      await this.revokes.resume(pair[1]);
      return new Response(null, { status: 101, webSocket: pair[0] });
    }
    if (!await this.isEnrolled(secret)) return new Response("Unknown phone", { status: 401 });
    this.sockets.closeAll(SocketClose.Replaced, PhoneSocketEnd.Replaced);
    this.answerCheck.finishAsAnswered();
    const interrupted = this.gateway.closeAllForGonePhone();
    const pair = new WebSocketPair();
    const tags = ["phone"];
    if (supportsSets(this.env, req.headers)) {
      tags.push(SET_SOCKET);
      if (req.headers.get(APPROVAL_HEADER) === SET_VERSION) tags.push(APPROVAL_SOCKET);
    }
    this.ctx.acceptWebSocket(pair[1], tags);
    this.sockets.markOpened(pair[1], this.nowMs());
    const seen = buildPhoneSeen(req.headers, this.nowMs());
    if (seen.platform === "ios" && tags.includes(SET_SOCKET)) seen.deviceSets = true;
    if (seen.deviceSets && tags.includes(APPROVAL_SOCKET)) seen.namedApprovals = true;
    await this.ctx.storage.put(StorageKey.Seen, seen);
    await this.billing.bill(interrupted);
    await this.sendRoute(pair[1]);
    await this.sendOwnerLink([pair[1]]);
    await this.revokes.resume(pair[1]);
    if (this.gateway.hasAwaitingWake()) {
      await this.wakeQueue.allowNextSilentPush(this.ctx.storage);
      this.gateway.notifyPhoneAwake();
    }
    await this.askForConnections();
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  private async sendRoute(ws: WebSocket): Promise<void> {
    const id = await findStoredPhoneId(this.ctx.storage);
    if (id === null || !isGatewayConfigured(this.env)) return;
    try {
      ws.send(buildRouteFrame(await buildRoutedValue(id, "", this.env.GATEWAY_ROUTE_KEY!)));
    } catch {
      console.warn("Phone route send failed");
    }
  }

  private async sendOwnerLink(sockets: WebSocket[]): Promise<void> {
    if (sockets.length === 0) return;
    const accountId = await this.findOwner();
    if (accountId === null) {
      this.sockets.send(buildOwnerFrame({ isLinked: false }), sockets);
      return;
    }
    const accountEmail = await findAccountEmail(this.env, accountId);
    if (await this.findOwner() === accountId) this.sockets.send(buildOwnerFrame({ isLinked: true, accountEmail }), sockets);
  }

  async tellAccountEmail(accountId: string): Promise<void> {
    if (await this.findOwner() === accountId) await this.sendOwnerLink(this.sockets.listAll());
  }

  private async acceptGatewayRequest(url: URL): Promise<Response> {
    const id = parseRequestId(url.searchParams.get("id"));
    if (id === null) return new Response("Bad request id", { status: 400 });
    if (!hasStoredAuth(await this.ctx.storage.get(StorageKey.Auth))) return new Response("Unknown phone", { status: 404 });
    const owner = await this.findOwner();
    const account = url.searchParams.get(GATEWAY_ACCOUNT_PARAM);
    if (owner === null || (account !== null && account !== owner)) return new Response(NOT_LINKED[1], { status: NOT_LINKED[0] });
    const admission = await decideRequestAdmission(this.getOwnerStub(owner), parsePurpose(url.searchParams.get(GATEWAY_PURPOSE_PARAM)), this.nowMs());
    if (await this.findOwner() !== owner) return new Response(NOT_LINKED[1], { status: NOT_LINKED[0] });
    if (admission.kind === "admitted" && url.searchParams.has(GATEWAY_POLL_PARAM)) return this.gateway.accept(id, admission.purpose);
    if (admission.kind === "admitted") return this.wakeQueue.openGatewaySocket({ ...this.buildWakeEdges(), id, purpose: admission.purpose });
    if (admission.kind === "over-limit") await this.billing.recordOverLimit(id, admission.purpose, admission.decision);
    return admission.reply;
  }

  async webSocketMessage(ws: WebSocket, raw: string | ArrayBuffer): Promise<void> {
    const requestId = this.gateway.findRequestId(ws);
    if (requestId !== null) return this.billing.bill(this.gateway.forwardRequest(ws, requestId, raw));
    this.answerCheck.finishAsAnswered();
    const reply = parseGatewayReply(raw);
    if (reply.kind === CONNECTION_ENDED && this.sockets.listAll().includes(ws)) return this.check.dropEnded(reply.ref);
    if (reply.kind !== "reply") return;
    if (await this.check.accept(ws, reply.frame)) return;
    if (await this.revokes.accept(ws, reply.frame)) {
      if (this.ctx.storage.kv.get(StorageKey.Retired) && !findDisconnect(this.ctx.storage)) this.sockets.closeAll(SocketClose.Deleted, "deleted");
      return;
    }
    const forwarded = this.gateway.forwardReply(reply.frame, raw);
    if (forwarded.isFileLinkAnswered) await this.billing.recordFileLinkRequest();
    return this.billing.bill(forwarded.flushes);
  }

  async tellAppReady(): Promise<void> {
    await this.askForConnections();
    await this.wakeQueue.wakeSilently({ ...this.buildWakeEdges(), requestId: randomHex(REQUEST_ID_BYTES) });
  }

  async askForConnections(): Promise<void> {
    await this.check.askWhenAgentsUse(this.sockets.listOpenWithSets().at(0));
  }

  async webSocketClose(ws: WebSocket, code?: number, reason?: string, wasClean = false): Promise<void> {
    if (wasClean) this.gateway.replyToRequestClose(ws);
    await this.handleSocketGone(ws, code, reason);
  }

  async webSocketError(ws: WebSocket): Promise<void> {
    await this.handleSocketGone(ws);
  }

  private async handleSocketGone(ws: WebSocket, code: number | null = null, reason = ""): Promise<void> {
    const requestId = this.gateway.findRequestId(ws);
    if (requestId !== null) return this.billing.bill(this.gateway.cancelUnended(ws, requestId, toCallEnd(reason)));
    this.sockets.reportEnd(ws, PhoneSocketEnd.Lost, code);
    this.revokes.stop(ws);
    if (this.sockets.listAll().some(other => other !== ws && other.readyState === WebSocket.OPEN)) return;
    const interrupted = this.gateway.closeAllForGonePhone();
    await this.saveLastSeen();
    await this.billing.bill(interrupted);
  }

  async disconnectPhoneIfSilent(): Promise<void> {
    if (await this.answerCheck.askPhone()) return;
    console.warn("Phone stopped answering");
    this.sockets.closeAll(SocketClose.Replaced, PhoneSocketEnd.Silent);
    const interrupted = this.gateway.closeAllForGonePhone(CallEnd.Silent);
    await this.saveLastSeen();
    await this.billing.bill(interrupted);
  }

  private async saveLastSeen(): Promise<void> {
    const seen = parseStoredPhoneSeen(await this.ctx.storage.get<unknown>(StorageKey.Seen));
    if (seen !== null) await this.ctx.storage.put(StorageKey.Seen, { ...seen, lastSeenMs: this.nowMs() });
  }

  async saveRelayRefusal(kind: RelayRefusalKind): Promise<void> {
    if (!hasStoredAuth(await this.ctx.storage.get(StorageKey.Auth))) return;
    await this.refusals.add(kind, this.nowMs());
  }

  async clearRelayRefusalCounts(accountId: string): Promise<boolean> {
    if (await this.findOwner() !== accountId) return false;
    await this.refusals.clearCounts();
    return true;
  }

  async listConnectionRecords(accountId: string): Promise<ConnectionRecord[]> {
    return await this.findOwner() === accountId ? this.log.listNewestFirst() : [];
  }

  async clearConnectionRecords(accountId: string): Promise<boolean> {
    if (await this.findOwner() !== accountId) return false;
    this.log.clear();
    return true;
  }

  async recordOfflineCall(accountId: string): Promise<void> {
    if (await this.findOwner() === accountId && !this.sockets.hasOpen()) this.log.recordUnsentCall(randomHex(REQUEST_ID_BYTES), GatewayPurpose.DeviceSet, CallEnd.Offline);
  }

  async recordOverLimitCall(accountId: string): Promise<void> {
    if (await this.findOwner() !== accountId) return;
    await this.saveRelayRefusal(RelayRefusalKind.OverLimit);
    await this.billing.recordOverLimitToolCall();
  }

  async supportsNamedApprovals(accountId: string, options?: { allowWake: boolean }): Promise<boolean> {
    if (await this.findOwner() !== accountId) return false;
    if (this.sockets.hasOpen()) return this.sockets.supportsNamedApprovals();
    const seen = parseStoredPhoneSeen(this.ctx.storage.kv.get(StorageKey.Seen));
    return options?.allowWake === true && seen?.platform === "ios" && !!seen.deviceSets && !!seen.namedApprovals && this.canWake();
  }

  async supportsDeviceSets(accountId: string, options?: { allowWake: boolean }): Promise<boolean> {
    if (await this.findOwner() !== accountId) return false;
    if (this.sockets.hasOpen()) return this.sockets.listOpenWithSets().length > 0;
    return options?.allowWake === true && this.canWake();
  }

  private canWake(): boolean {
    return this.apns !== null && this.wakeQueue.canWake(this.ctx.storage);
  }

  async findPhoneStatus(accountId: string, picker = false): Promise<PhoneStatus | null> {
    if (await this.findOwner() !== accountId) return null;
    const seen = parseStoredPhoneSeen(await this.ctx.storage.get<unknown>(StorageKey.Seen));
    const choice = picker && await this.ctx.storage.get<unknown>(StorageKey.Picker);
    const isConnected = this.sockets.hasOpen();
    return {
      ...buildPhoneStatus(seen, choice, isConnected, this.nowMs()),
      ...(!isConnected && this.canWake() && { isAsleep: true }),
      refusals: await this.refusals.getAll(),
      agentsToDrop: this.revokes.count(),
    };
  }
}
