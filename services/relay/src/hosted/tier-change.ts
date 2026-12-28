import { isJsonObject } from "../shared/logic.ts";
import { ACCOUNT_ID } from "../owner/owner-session.ts";
import { isTierAbove, parseTier, Tier, toHighestTier } from "../usage/tier.ts";

export interface TierChange {
  subscriptionId: string;
  tier: Tier;
  eventId: string;
  changedAtMs: number;
}

export enum TierChangeOutcome {
  Applied = "applied",
  Dropped = "dropped",
  Duplicate = "duplicate",
  Stale = "stale",
}

export interface Subscriptions {
  changes: TierChange[];
  droppedThroughMs: number;
}

export type StoredSubscriptions = { kind: "subscriptions"; subscriptions: Subscriptions } | { kind: "unreadable" };

export interface SubscriptionsDecision {
  outcome: TierChangeOutcome;
  subscriptions: Subscriptions;
}

export const SUBSCRIPTIONS_MAX = 4;
export const NO_SUBSCRIPTIONS: Subscriptions = { changes: [], droppedThroughMs: 0 };

const PROVIDER_ID = ACCOUNT_ID;

export function buildTierChange(subscriptionId: string, tier: Tier, eventId: string, changedAtMs: number): TierChange | null {
  const isTime = Number.isSafeInteger(changedAtMs) && changedAtMs > 0;
  return PROVIDER_ID.test(subscriptionId) && PROVIDER_ID.test(eventId) && isTime ? { subscriptionId, tier, eventId, changedAtMs } : null;
}

export function parseStoredSubscriptions(value: unknown): StoredSubscriptions {
  if (value === undefined) return { kind: "subscriptions", subscriptions: NO_SUBSCRIPTIONS };
  if (!isJsonObject(value) || !Array.isArray(value.changes) || value.changes.length > SUBSCRIPTIONS_MAX) return { kind: "unreadable" };
  const { droppedThroughMs } = value;
  if (typeof droppedThroughMs !== "number" || !Number.isSafeInteger(droppedThroughMs) || droppedThroughMs < 0) return { kind: "unreadable" };
  const changes = value.changes.map(parseStoredChange);
  const ids = new Set(changes.map((change) => change?.subscriptionId));
  if (changes.some((change) => change === null) || ids.size !== changes.length) return { kind: "unreadable" };
  return { kind: "subscriptions", subscriptions: { changes: changes as TierChange[], droppedThroughMs } };
}

function parseStoredChange(value: unknown): TierChange | null {
  if (!isJsonObject(value) || typeof value.subscriptionId !== "string" || typeof value.eventId !== "string" || typeof value.changedAtMs !== "number") return null;
  const tier = parseTier(value.tier);
  return tier === null ? null : buildTierChange(value.subscriptionId, tier, value.eventId, value.changedAtMs);
}

export function decideTierChange(stored: TierChange, change: TierChange): TierChangeOutcome {
  if (stored.changedAtMs === change.changedAtMs && stored.eventId === change.eventId) return TierChangeOutcome.Duplicate;
  return isOrderedBefore(stored, change) ? TierChangeOutcome.Applied : TierChangeOutcome.Stale;
}

export function decideSubscriptions(stored: Subscriptions, change: TierChange): SubscriptionsDecision {
  const previous = stored.changes.find((entry) => entry.subscriptionId === change.subscriptionId) ?? null;
  const outcome = previous === null ? decideUnknownSubscription(stored, change) : decideTierChange(previous, change);
  if (outcome !== TierChangeOutcome.Applied) return { outcome, subscriptions: stored };
  const changes = previous === null ? [...stored.changes, change] : stored.changes.map((entry) => (entry === previous ? change : entry));
  if (changes.length <= SUBSCRIPTIONS_MAX) return { outcome, subscriptions: { changes, droppedThroughMs: stored.droppedThroughMs } };
  const dropped = changes.reduce((lowest, entry) => (isRankedBelow(entry, lowest) ? entry : lowest));
  const subscriptions = { changes: changes.filter((entry) => entry !== dropped), droppedThroughMs: Math.max(stored.droppedThroughMs, dropped.changedAtMs) };
  return { outcome: dropped === change ? TierChangeOutcome.Dropped : TierChangeOutcome.Applied, subscriptions };
}

export function isSubscriptionsChanged(outcome: TierChangeOutcome): boolean {
  return outcome === TierChangeOutcome.Applied || outcome === TierChangeOutcome.Dropped;
}

function decideUnknownSubscription(stored: Subscriptions, change: TierChange): TierChangeOutcome {
  return change.changedAtMs > stored.droppedThroughMs ? TierChangeOutcome.Applied : TierChangeOutcome.Stale;
}

function isOrderedBefore(entry: TierChange, other: TierChange): boolean {
  if (entry.changedAtMs !== other.changedAtMs) return entry.changedAtMs < other.changedAtMs;
  return entry.eventId < other.eventId;
}

function isRankedBelow(entry: TierChange, other: TierChange): boolean {
  if (entry.tier !== other.tier) return isTierAbove(other.tier, entry.tier);
  return isOrderedBefore(entry, other);
}

export function toAccountTier(subscriptions: Subscriptions): Tier {
  return toHighestTier(subscriptions.changes.map((entry) => entry.tier));
}
