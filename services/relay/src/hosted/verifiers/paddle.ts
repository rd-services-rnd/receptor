import { parseJsonObject } from "../../shared/json-object.ts";
import { type BillingEvent, type BillingVerifier, SignatureCheck } from "../billing-event.ts";
import { parseBilledAccount } from "../billing-account.ts";
import { concatBytes, hmacSha256Hex, isJsonObject, isSameHex } from "../../shared/logic.ts";
import { findHighestTier, Tier } from "../../usage/tier.ts";
import { buildTierChange } from "../tier-change.ts";
import { parsePriceTiers, type PriceTiers } from "../plans.ts";

export const PADDLE_SIGNATURE_HEADER = "Paddle-Signature";
export const PADDLE_SIGNATURE_TOLERANCE_MS = 5 * 60_000;

export const PADDLE_IS_PAID_BY_STATUS: Record<string, boolean> = {
  active: true,
  trialing: true,
  past_due: true,
  paused: false,
  canceled: false,
};

const EVENT_TYPES: ReadonlySet<string> = new Set([
  "subscription.created",
  "subscription.updated",
  "subscription.canceled",
  "subscription.past_due",
  "subscription.paused",
  "subscription.resumed",
]);
const TIMESTAMP = /^[1-9][0-9]{0,11}$/;
const SIGNATURE = /^[0-9a-f]{64}$/;
const OCCURRED_AT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?(Z|[+-]\d{2}:\d{2})$/;

interface PaddleSignature {
  timestampSeconds: number;
  signatures: string[];
}

export function parsePaddleSignature(header: string | null): PaddleSignature | null {
  let timestamp: string | null = null;
  const signatures: string[] = [];
  for (const part of (header ?? "").split(";")) {
    const at = part.indexOf("=");
    const [name, value] = at < 0 ? [part, ""] : [part.slice(0, at).trim(), part.slice(at + 1).trim()];
    if (name === "ts") {
      if (timestamp !== null || !TIMESTAMP.test(value)) return null;
      timestamp = value;
    } else if (name === "h1") {
      if (!SIGNATURE.test(value)) return null;
      signatures.push(value);
    } else {
      return null;
    }
  }
  return timestamp === null || signatures.length === 0 ? null : { timestampSeconds: Number(timestamp), signatures };
}

export async function checkPaddleSignature(headers: Headers, rawBody: Uint8Array, secret: string, nowMs: number): Promise<SignatureCheck> {
  const parsed = parsePaddleSignature(headers.get(PADDLE_SIGNATURE_HEADER));
  if (parsed === null) return SignatureCheck.Bad;
  const expected = await hmacSha256Hex(secret, buildSignedBytes(parsed.timestampSeconds, rawBody));
  if (!parsed.signatures.some((signature) => isSameHex(signature, expected))) return SignatureCheck.Bad;
  const isFresh = Math.abs(nowMs - parsed.timestampSeconds * 1000) <= PADDLE_SIGNATURE_TOLERANCE_MS;
  return isFresh ? SignatureCheck.Valid : SignatureCheck.Expired;
}

function buildSignedBytes(timestampSeconds: number, rawBody: Uint8Array): Uint8Array {
  const prefix = new TextEncoder().encode(`${timestampSeconds}:`);
  const bytes = concatBytes(prefix, rawBody);
  return bytes;
}

export function parsePaddleEvent(bodyText: string, priceTiers: PriceTiers): BillingEvent {
  const event = parseJsonObject(bodyText, "Paddle event unreadable");
  if (event === null || typeof event.event_type !== "string") return { kind: "unreadable" };
  if (!EVENT_TYPES.has(event.event_type)) return { kind: "ignored" };
  const { event_id: eventId, occurred_at: occurredAt, data } = event;
  if (typeof eventId !== "string" || typeof occurredAt !== "string" || !OCCURRED_AT.test(occurredAt) || !isJsonObject(data)) return { kind: "unreadable" };
  const isPaid = typeof data.status === "string" && Object.hasOwn(PADDLE_IS_PAID_BY_STATUS, data.status) ? PADDLE_IS_PAID_BY_STATUS[data.status] : null;
  const priceIds = parseItemPriceIds(data.items);
  if (isPaid === null || priceIds === null || typeof data.id !== "string") return { kind: "unreadable" };
  const ended = buildTierChange(data.id, Tier.Free, eventId, Date.parse(occurredAt));
  if (ended === null) return { kind: "unreadable" };
  const account = parseBilledAccount(data.custom_data);
  if (account === null) return { kind: "no-account" };
  if (!isPaid) return { kind: "change", account, change: ended };
  if (priceTiers.kind === "unset") return { kind: "prices-unset", account };
  const tier = findHighestTier(priceIds.flatMap((id) => priceTiers.tiers.get(id) ?? []));
  return tier === null ? { kind: "unknown-price", account } : { kind: "change", account, change: { ...ended, tier } };
}

function parseItemPriceIds(items: unknown): string[] | null {
  if (!Array.isArray(items)) return null;
  const ids = items.map((item) => (isJsonObject(item) && isJsonObject(item.price) && typeof item.price.id === "string" ? item.price.id : null));
  return ids.every((id) => id !== null) ? ids as string[] : null;
}

export const PADDLE_VERIFIER: BillingVerifier = {
  secretOf: (env) => env.PADDLE_WEBHOOK_SECRET,
  priceTiersOf: parsePriceTiers,
  checkSignature: checkPaddleSignature,
  parseEvent: parsePaddleEvent,
};
