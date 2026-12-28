import { GatewayPurpose } from "../gateway/gateway-frame.ts";
import { buildOverLimitReply, buildRetryReply, NOT_LINKED, OVER_TIER_LIMIT, OverLimit, TOO_MANY_READS } from "../gateway/retry-reply.ts";
import type { LimitDecision, OverDecision, OwnerDO } from "../owner/owner.ts";
import { UncountedRequest } from "../usage/uncounted-requests.ts";

type Owner = DurableObjectStub<OwnerDO>;

export type RequestAdmission =
  | { kind: "admitted"; purpose: GatewayPurpose }
  | { kind: "refused"; reply: Response }
  | { kind: "over-limit"; purpose: GatewayPurpose; reply: Response; decision: LimitDecision | null };

export function parsePurpose(value: string | null): GatewayPurpose {
  return Object.values(GatewayPurpose).find((purpose) => purpose === value) ?? GatewayPurpose.Request;
}

export async function decideRequestAdmission(owner: Owner, purpose: GatewayPurpose, nowMs: number): Promise<RequestAdmission> {
  if (purpose === GatewayPurpose.Narrow) return { kind: "admitted", purpose };
  if (await owner.isBlocked()) return { kind: "refused", reply: new Response(NOT_LINKED[1], { status: NOT_LINKED[0] }) };
  if (purpose === GatewayPurpose.OwnerRead) {
    return await owner.admitUncounted(UncountedRequest.OwnerRead, nowMs) ? { kind: "admitted", purpose } : { kind: "refused", reply: buildRetryReply(...TOO_MANY_READS) };
  }
  return purpose === GatewayPurpose.FileLink ? decideFileLink(owner, nowMs) : decideAgentRequest(owner, purpose, nowMs);
}

async function decideAgentRequest(owner: Owner, purpose: GatewayPurpose, nowMs: number): Promise<RequestAdmission> {
  const decision = await owner.decideDataLimit(nowMs);
  return decision.state.kind === "over" ? toOverLimit(purpose, { ...decision, state: decision.state }) : { kind: "admitted", purpose };
}

async function decideFileLink(owner: Owner, nowMs: number): Promise<RequestAdmission> {
  const purpose = GatewayPurpose.FileLink;
  const admission = await owner.decideFileLinkAdmission(nowMs);
  if (admission.kind === "over-file-links") {
    return { kind: "over-limit", purpose, reply: buildOverLimitReply(OverLimit.FileLinks, admission.retryAfterSeconds), decision: null };
  }
  return admission.kind === "over-fair-use" ? toOverLimit(purpose, admission.decision) : { kind: "admitted", purpose };
}

function toOverLimit(purpose: GatewayPurpose, decision: OverDecision): RequestAdmission {
  const { state, tier } = decision;
  return { kind: "over-limit", purpose, reply: buildOverLimitReply(OVER_TIER_LIMIT[state.limit][tier], state.retryAfterSeconds), decision };
}
