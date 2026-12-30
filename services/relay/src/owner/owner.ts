import { parseClerkStatus } from "./clerk-status.ts";
import { DurableObject } from "cloudflare:workers";
import type { Env } from "../env.ts";
import { isJsonObject, isSameHex, randomHex, sha256Hex } from "../shared/logic.ts";
import { ACCOUNT_PHONES_MAX, type AccountPhoneAdd, findReplacedPhone, type PhoneLinkChoice, parseStoredPhones } from "./account-phones.ts";
import { ENROL_GRANT_TTL_MS, parseStoredEnrolGrant, type StoredEnrolGrant } from "./enrol-grant.ts";
import { LINK_TRY_WINDOW_MS, LINK_TRIES_MAX } from "./link-code.ts";
import { parseAccountLabel } from "./owner-session.ts";
import { buildLimitNoticeKey, type FairUseLimits, toFileLinkLimitState, type LimitState, toLimitState, toMonthlyLimitState } from "../usage/limits.ts";
import { findTierLimits, Tier } from "../usage/tier.ts";
import { addToMinute, type MinuteCount, UNCOUNTED_PER_MINUTE, type UncountedRequest } from "../usage/uncounted-requests.ts";
import { addUsage, planUsageExpiry, parseUsage, toCount, toDayKey, toFileLinkDayKey, toMonthKey, toUtcDate, toUtcMonth, type UsageCounts, UsageKey } from "../usage/meter.ts";

export interface TierLimitState {
  tier: Tier;
  state: LimitState;
}

export interface LimitDecision extends TierLimitState {
  isNoticeDue: boolean;
}

export type OverDecision = LimitDecision & { state: Extract<LimitState, { kind: "over" }> };

export type FileLinkAdmission =
  | { kind: "admitted" }
  | { kind: "over-fair-use"; decision: OverDecision }
  | { kind: "over-file-links"; retryAfterSeconds: number };

const ONE_CALL: UsageCounts = { requests: 1, bytes: 0, durationMs: 0 };

export interface UsageReport {
  day: UsageCounts & { date: string };
  month: UsageCounts & { month: string };
}

export enum OwnerKey {
  ClerkStatus = "clerk_status",
  AgentSet = "agent-set/",
  StartedAgentSet = "agent-set-started/",
  Phones = "phones",
  LinkTries = "link-tries",
  LimitNotice = "limit-notice",
  EnrolGrant = "enrol-grant",
  AccountEmail = "account_email",
  EndedSession = "ended-session/",
}

const AGENT_SET_ID_BYTES = 16;

export interface AgentSetOpening {
  id: string;
  isSignedInBefore: boolean;
}

interface LinkTries {
  count: number;
  windowStartMs: number;
}

export class OwnerDO extends DurableObject<Env> {
  private readonly uncounted = new Map<UncountedRequest, MinuteCount>();

  protected clerkStatus() {
    return parseClerkStatus(this.ctx.storage.kv.get(OwnerKey.ClerkStatus));
  }

  isBlocked(issuedAt?: number) {
    const status = this.clerkStatus();
    return status.state !== "active" || (status.revokedAt > 0 && issuedAt !== undefined && issuedAt <= status.revokedAt);
  }

  isSessionEnded(ref: string, issuedAtMs: number): boolean {
    return this.isBlocked(issuedAtMs) || this.ctx.storage.kv.get(OwnerKey.EndedSession + ref) !== undefined;
  }

  endSession(ref: string, expiresAtMs: number, nowMs: number): void {
    if (this.isBlocked()) return;
    for (const [key, endsAtMs] of this.listEndedSessions()) if (typeof endsAtMs !== "number" || endsAtMs <= nowMs) this.ctx.storage.kv.delete(key);
    this.ctx.storage.kv.put(OwnerKey.EndedSession + ref, expiresAtMs);
  }

  private listEndedSessions(): [string, unknown][] {
    return [...this.ctx.storage.kv.list<unknown>({ prefix: OwnerKey.EndedSession })];
  }

  async openAgentSet(clientId: string, issuedAt: number): Promise<AgentSetOpening | null> {
    if (this.isBlocked(issuedAt)) return null;
    const existing = await this.findSetForSignIn(await sha256Hex(clientId));
    if (existing !== null) return { id: existing, isSignedInBefore: true };
    const id = randomHex(AGENT_SET_ID_BYTES);
    this.ctx.storage.kv.put(OwnerKey.StartedAgentSet + id, true);
    await this.getAgentSet(id).create(this.getAccount(), clientId);
    return { id, isSignedInBefore: false };
  }

  async findSetForSignIn(clientHash: string): Promise<string | null> {
    const targets = [];
    for (const [id, stored] of this.ctx.storage.kv.list<unknown>({ prefix: OwnerKey.AgentSet })) {
      if (stored === clientHash) targets.push(await this.findSignInTarget(id.slice(OwnerKey.AgentSet.length)));
    }
    const [best] = targets.filter((target) => target !== null).sort((a, b) => Number(b.isSignedIn) - Number(a.isSignedIn) || b.lastUsedAtMs - a.lastUsedAtMs);
    return best?.id ?? null;
  }

  private async findSignInTarget(id: string) {
    const target = await this.getAgentSet(id).findSignInTarget(this.getAccount()).catch(skipUnreadableSet);
    return target && { id, ...target };
  }

  async saveAgentSet(id: string, issuedAt: number, clientHash: string): Promise<boolean> {
    if (this.isBlocked(issuedAt)) return false;
    const isFirstSignIn = this.ctx.storage.kv.get(OwnerKey.AgentSet + id) === undefined;
    if (isFirstSignIn && await this.findSetForSignIn(clientHash) !== null) return false;
    this.ctx.storage.kv.put(OwnerKey.AgentSet + id, clientHash);
    this.ctx.storage.kv.delete(OwnerKey.StartedAgentSet + id);
    return true;
  }

  deleteAgentSet(id: string): void {
    this.ctx.storage.kv.delete(OwnerKey.AgentSet + id);
    this.ctx.storage.kv.delete(OwnerKey.StartedAgentSet + id);
  }

  listAgentSets(): string[] {
    return [OwnerKey.AgentSet, OwnerKey.StartedAgentSet].flatMap((prefix) =>
      [...this.ctx.storage.kv.list({ prefix })].map(([key]) => key.slice(prefix.length)));
  }

  private getAgentSet(id: string) {
    return this.env.AGENT_SET.get(this.env.AGENT_SET.idFromName(id));
  }

  findAccountEmail(): string | null {
    return parseAccountLabel(this.ctx.storage.kv.get<unknown>(OwnerKey.AccountEmail));
  }

  async saveAccountEmail(email: string): Promise<void> {
    if (this.isBlocked() || this.findAccountEmail() === email) return;
    this.ctx.storage.kv.put(OwnerKey.AccountEmail, email);
    const account = this.getAccount();
    const told = await Promise.allSettled(this.listPhones().map((id) => this.env.PHONE.get(this.env.PHONE.idFromName(id)).tellAccountEmail(account)));
    if (told.some(({ status }) => status === "rejected")) console.warn("Account name not sent to every phone; each hears it when it next connects");
  }

  listPhones(): string[] {
    return parseStoredPhones(this.ctx.storage.kv.get<unknown>(OwnerKey.Phones));
  }

  addPhoneInPlaceOf(phoneId: string, replacing: string | null): AccountPhoneAdd {
    if (this.isBlocked()) return { kind: "full" };
    const phones = this.listPhones();
    const replaced = findReplacedPhone(phones, phoneId, replacing);
    const kept = phones.filter((id) => id !== replaced);
    if (!kept.includes(phoneId) && kept.length >= ACCOUNT_PHONES_MAX) return { kind: "full" };
    this.savePhones(kept.includes(phoneId) ? kept : [...kept, phoneId]);
    this.ctx.storage.kv.delete(OwnerKey.LinkTries);
    return { kind: "added", replaced };
  }

  async removePhone(phoneId: string): Promise<void> {
    const phones = this.listPhones();
    if (phones.includes(phoneId)) this.savePhones(phones.filter((id) => id !== phoneId));
    await this.removePhoneFromAgents(phoneId);
  }

  async removePhoneFromAgents(phoneId: string, ref?: string): Promise<boolean> {
    const account = this.getAccount();
    const removals = await Promise.all(this.listAgentSets().map((id) => this.getAgentSet(id).removePhone(account, phoneId, ref).catch(skipUnreadableSet)));
    return removals.some((endings) => endings !== null);
  }

  async removeReplacedPhoneFromAgents(phoneId: string): Promise<void> {
    const account = this.getAccount();
    await Promise.all(this.listAgentSets().map((id) => this.getAgentSet(id).removeReplacedPhone(account, phoneId).catch(skipUnreadableSet)));
  }

  private getAccount(): string {
    const { name } = this.ctx.id;
    if (name === undefined) throw new Error("Account opened without its id");
    return name;
  }

  private savePhones(phones: string[]): void {
    this.ctx.storage.kv.put(OwnerKey.Phones, phones);
  }

  createEnrolGrant(secretHash: string, challenge: string, nowMs: number, linkChoice: PhoneLinkChoice): void {
    if (this.isBlocked()) return;
    this.ctx.storage.kv.put(OwnerKey.EnrolGrant, { secretHash, challenge, expiresAtMs: nowMs + ENROL_GRANT_TTL_MS, linkChoice } satisfies StoredEnrolGrant);
  }

  takeEnrolGrant(secretHash: string, challenge: string, nowMs: number): PhoneLinkChoice | null {
    const stored = parseStoredEnrolGrant(this.ctx.storage.kv.get<unknown>(OwnerKey.EnrolGrant));
    if (stored === null) return null;
    if (stored.expiresAtMs <= nowMs) {
      this.ctx.storage.kv.delete(OwnerKey.EnrolGrant);
      return null;
    }
    if (!isSameHex(stored.secretHash, secretHash) || stored.challenge !== challenge) return null;
    this.ctx.storage.kv.delete(OwnerKey.EnrolGrant);
    return stored.linkChoice;
  }

  listUsage(nowMs: number): UsageReport {
    return {
      day: { date: toUtcDate(nowMs), ...parseUsage(this.ctx.storage.kv.get<unknown>(toDayKey(nowMs))) },
      month: { month: toUtcMonth(nowMs), ...parseUsage(this.ctx.storage.kv.get<unknown>(toMonthKey(nowMs))) },
    };
  }

  recordUsage(usage: UsageCounts, nowMs: number): void {
    if (this.clerkStatus().state === "deleted") return;
    const [day, month] = [toDayKey(nowMs), toMonthKey(nowMs)];
    const storedDay = this.ctx.storage.kv.get<unknown>(day);
    this.ctx.storage.kv.put(day, addUsage(parseUsage(storedDay), usage));
    this.ctx.storage.kv.put(month, addUsage(parseUsage(this.ctx.storage.kv.get<unknown>(month)), usage));
    if (storedDay === undefined) this.ctx.waitUntil(this.expireUsage(nowMs));
  }

  admitUncounted(request: UncountedRequest, nowMs: number): boolean {
    const minute = addToMinute(this.uncounted.get(request), nowMs);
    this.uncounted.set(request, minute);
    return minute.count <= UNCOUNTED_PER_MINUTE[request];
  }

  admitToolCall(nowMs: number): TierLimitState {
    const limit = this.findCallLimit(nowMs);
    if (limit.state.kind === "within") this.recordUsage(ONE_CALL, nowMs);
    return limit;
  }

  decideCallLimit(nowMs: number): LimitDecision {
    return this.addNotice(this.findCallLimit(nowMs));
  }

  decideDataLimit(nowMs: number): LimitDecision {
    return this.addNotice(this.findDataLimit(nowMs));
  }

  decideFileLinkAdmission(nowMs: number): FileLinkAdmission {
    if (this.env.LIMITS_ENABLED === "false") return { kind: "admitted" };
    const decision = this.decideDataLimit(nowMs);
    if (decision.state.kind === "over") return { kind: "over-fair-use", decision: { ...decision, state: decision.state } };
    const state = toFileLinkLimitState(toCount(this.ctx.storage.kv.get<unknown>(toFileLinkDayKey(nowMs))), nowMs);
    return state.kind === "over" ? { kind: "over-file-links", retryAfterSeconds: state.retryAfterSeconds } : { kind: "admitted" };
  }

  recordFileLinkRequest(nowMs: number): void {
    if (this.clerkStatus().state === "deleted") return;
    const key = toFileLinkDayKey(nowMs);
    const stored = this.ctx.storage.kv.get<unknown>(key);
    this.ctx.storage.kv.put(key, toCount(stored) + 1);
    if (stored === undefined) this.ctx.waitUntil(this.expireUsage(nowMs));
  }

  recordGatewayUsage(usage: UsageCounts, atMs: number, nowMs: number): LimitDecision {
    this.recordUsage(usage, atMs);
    return this.decideDataLimit(nowMs);
  }

  clearLimitNotice(notice: string): void {
    if (this.ctx.storage.kv.get<unknown>(OwnerKey.LimitNotice) === notice) this.ctx.storage.kv.delete(OwnerKey.LimitNotice);
  }

  findTier(): Tier {
    return Tier.Free;
  }

  private findCallLimit(nowMs: number): TierLimitState {
    return this.findLimit((limits) => {
      const { day, month } = this.listUsage(nowMs);
      return toLimitState(day, month, nowMs, limits);
    });
  }

  private findDataLimit(nowMs: number): TierLimitState {
    return this.findLimit((limits) => toMonthlyLimitState(this.listUsage(nowMs).month, nowMs, limits));
  }

  private findLimit(toState: (limits: FairUseLimits) => LimitState): TierLimitState {
    if (this.env.LIMITS_ENABLED === "false") return { tier: Tier.Free, state: { kind: "within" } };
    const tier = this.findTier();
    return { tier, state: toState(findTierLimits(tier, this.env)) };
  }

  private addNotice(limit: TierLimitState): LimitDecision {
    if (limit.state.kind === "within") return { ...limit, isNoticeDue: false };
    const notice = buildLimitNoticeKey(limit.state);
    if (this.ctx.storage.kv.get<unknown>(OwnerKey.LimitNotice) === notice) return { ...limit, isNoticeDue: false };
    this.ctx.storage.kv.put(OwnerKey.LimitNotice, notice);
    return { ...limit, isNoticeDue: true };
  }

  protected deleteAccountData(): void {
    this.ctx.storage.kv.delete(OwnerKey.AccountEmail);
    for (const key of this.listUsageKeys()) this.ctx.storage.kv.delete(key);
    for (const [key] of this.listEndedSessions()) this.ctx.storage.kv.delete(key);
    this.ctx.storage.kv.delete(OwnerKey.LimitNotice);
  }

  private listUsageKeys(): string[] {
    return [...this.ctx.storage.kv.list<unknown>({ prefix: UsageKey.Prefix })].map(([key]) => key);
  }

  async alarm() {
    await this.expireUsage(Date.now());
  }

  private async expireUsage(nowMs: number) {
    const { expired, nextMs } = planUsageExpiry(this.listUsageKeys(), nowMs);
    for (const key of expired) this.ctx.storage.kv.delete(key);
    if (nextMs !== undefined) await this.ctx.storage.setAlarm(nextMs);
  }

  reserveLinkTry(nowMs: number): boolean {
    const tries = this.findTriesInWindow(nowMs);
    if (tries.count >= LINK_TRIES_MAX) return false;
    this.ctx.storage.kv.put(OwnerKey.LinkTries, { count: tries.count + 1, windowStartMs: tries.windowStartMs } satisfies LinkTries);
    return true;
  }

  private findTriesInWindow(nowMs: number): LinkTries {
    const stored = this.ctx.storage.kv.get<unknown>(OwnerKey.LinkTries);
    const { count, windowStartMs } = isJsonObject(stored) ? stored : {};
    const isCurrent = typeof count === "number" && typeof windowStartMs === "number" && nowMs - windowStartMs < LINK_TRY_WINDOW_MS;
    return isCurrent ? { count, windowStartMs } : { count: 0, windowStartMs: nowMs };
  }
}

function skipUnreadableSet(): null {
  console.warn("Agent connection skipped; it couldn't be read");
  return null;
}
