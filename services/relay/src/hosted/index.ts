import { CLERK_WEBHOOK, serveClerkWebhook } from "./clerk-webhook.ts";
import relay from "../index.ts";
import type { BillingAccountEnv } from "./billing-account.ts";
import type { BillingSecretEnv } from "./billing-event.ts";
import type { CheckoutEnv } from "./checkout.ts";
import type { Env } from "../env.ts";
import { isControlHost } from "../shared/logic.ts";
import { buildPlans } from "./hosted-plans.ts";
import { parseTierWebhookTarget, serveTierWebhook } from "./tier-webhook.ts";
import { parseSiteTarget, type SiteEnv } from "./site-path.ts";
import { serveSitePage } from "./site-route.ts";
import { OwnerDO } from "./owner.ts";

export { AgentSetDO, ApnsTokenDO, PhoneDO, LinkCodesDO } from "../index.ts";
export { OwnerDO };

export interface HostedEnv extends Env, BillingAccountEnv, BillingSecretEnv, CheckoutEnv, SiteEnv {
  CLERK_WEBHOOK_SIGNING_SECRET?: string;
  OWNER: DurableObjectNamespace<OwnerDO>;
}

export default {
  async fetch(req: Request, env: HostedEnv, ctx?: ExecutionContext): Promise<Response> {
    const url = new URL(req.url);
    const site = parseSiteTarget(req.method, url.hostname, url.pathname, env);
    if (site.kind === "page") return serveSitePage(req, env, site);
    if (isControlHost(url.hostname, env.ZONE, env.CONTROL_LABEL)) {
      if (req.method === CLERK_WEBHOOK.method && url.pathname === CLERK_WEBHOOK.path) return serveClerkWebhook(req, env);
      const webhook = parseTierWebhookTarget(req.method, url.pathname, env);
      if (webhook.kind === "webhook") return serveTierWebhook(req, env, webhook, Date.now());
    }
    return relay.fetch(req, { ...env, OWNER_AUTH: "clerk", plans: buildPlans(env) }, ctx);
  },
} satisfies ExportedHandler<HostedEnv>;
