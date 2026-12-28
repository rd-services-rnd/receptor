import type { HostedEnv as Env } from "./index.ts";
import { type BillingVerifier, SignatureCheck } from "./billing-event.ts";
import { isBilledAccountTrue } from "./billing-account.ts";
import { buildTooLargeReply, readBodyBytes } from "../gateway/forward-input.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { PADDLE_VERIFIER } from "./verifiers/paddle.ts";
import type { PriceTiers } from "./plans.ts";

export enum BillingProvider {
  Paddle = "paddle",
}

export const TIER_WEBHOOK_PATH = "/v1/billing/webhook/";

const VERIFIERS: Record<BillingProvider, BillingVerifier> = {
  [BillingProvider.Paddle]: PADDLE_VERIFIER,
};

export type TierWebhookTarget =
  | { kind: "webhook"; verifier: BillingVerifier; secret: string; accountKey: string; priceTiers: PriceTiers }
  | { kind: "none" };

export function parseTierWebhookTarget(method: string, pathname: string, env: Env): TierWebhookTarget {
  if (method !== "POST" || !pathname.startsWith(TIER_WEBHOOK_PATH)) return { kind: "none" };
  const provider = pathname.slice(TIER_WEBHOOK_PATH.length);
  const verifier = Object.hasOwn(VERIFIERS, provider) ? VERIFIERS[provider as BillingProvider] : null;
  const secret = verifier?.secretOf(env);
  const accountKey = env.BILLING_ACCOUNT_KEY;
  if (!verifier || !secret || !accountKey) return { kind: "none" };
  return { kind: "webhook", verifier, secret, accountKey, priceTiers: verifier.priceTiersOf(env) };
}

export async function serveTierWebhook(req: Request, env: Env, target: Extract<TierWebhookTarget, { kind: "webhook" }>, nowMs: number): Promise<Response> {
  const rawBody = await readBodyBytes(req);
  if (rawBody === null) return buildTooLargeReply();
  const signature = await target.verifier.checkSignature(req.headers, rawBody, target.secret, nowMs);
  if (signature === SignatureCheck.Bad) return refuse("bad signature", 401, "bad_signature");
  if (signature === SignatureCheck.Expired) return refuse("outside the time tolerance", 401, "stale_signature");
  const event = target.verifier.parseEvent(new TextDecoder().decode(rawBody), target.priceTiers);
  if (event.kind === "unreadable") return refuse("unreadable event", 400, "unreadable_event");
  if (event.kind === "ignored") return buildJsonReply({ outcome: "ignored" }, 200, NO_STORE);
  if (event.kind === "no-account" || !await isBilledAccountTrue(event.account, target.accountKey)) return refuse("wrong account", 403, "wrong_account");
  if (event.kind === "prices-unset") return refuse("prices not set", 503, "prices_unset");
  if (event.kind === "unknown-price") {
    console.warn("Tier webhook ignored: unknown price");
    return buildJsonReply({ outcome: "ignored" }, 200, NO_STORE);
  }
  const outcome = await env.OWNER.get(env.OWNER.idFromName(event.account.accountId)).applyTierChange(event.change);
  return buildJsonReply({ outcome }, 200, NO_STORE);
}

function refuse(why: string, status: number, error: string): Response {
  console.warn(`Tier webhook refused: ${why}`);
  return buildJsonReply({ error }, status, NO_STORE);
}
