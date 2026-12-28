import type { PageSources } from "../owner/owner-pages.ts";
import type { SignedInRequest } from "../owner/owner-request.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import type { Tier } from "../usage/tier.ts";
import { buildFailureReply } from "./api-replies.ts";
import { ApiError, type PlansReply } from "./owner-api.ts";

export interface Plans {
  checkoutSources: PageSources;
  toName(tier: Tier): string;
  build(tier: Tier, accountId: string): Promise<PlansReply>;
}

export async function servePlans({ env, session: { accountId } }: SignedInRequest): Promise<Response> {
  if (env.plans === undefined) return buildFailureReply(ApiError.NotSetUp);
  const tier = await env.OWNER.get(env.OWNER.idFromName(accountId)).findTier();
  return buildJsonReply(await env.plans.build(tier, accountId), 200, NO_STORE);
}
