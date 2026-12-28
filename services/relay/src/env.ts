import type { ApnsEnv } from "./phone/apns.ts";
import type { ApnsTokenDO } from "./phone/shared-apns-token.ts";
import type { AppleRevocationEnv } from "./owner/apple-revocation.ts";
import type { OidcEnv } from "./owner/owner-oidc.ts";
import type { AgentSetDO } from "./sets/agent-set.ts";
import type { PhoneDO } from "./phone/phone.ts";
import type { VersionEnv } from "./control/version.ts";
import type { GatewayEnv } from "./gateway/gateway-route.ts";
import type { OwnerDO } from "./owner/owner.ts";
import type { LinkCodesDO } from "./owner/link-codes.ts";
import type { OwnerSignInEnv } from "./owner/owner-session.ts";
import type { NarrowEnv } from "./owner/narrow-command.ts";
import type { TierEnv } from "./usage/tier.ts";
import type { UpdatesEnv } from "./control/update-feed.ts";
import type { Plans } from "./api/plans.ts";
import type { CallTotalsEnv } from "./phone/call-totals.ts";

export interface Env extends OidcEnv, VersionEnv, GatewayEnv, OwnerSignInEnv, NarrowEnv, TierEnv, UpdatesEnv, ApnsEnv, AppleRevocationEnv, CallTotalsEnv {
  waitForPhoneAccess?: (task: Promise<unknown>) => void;
  APNS_TOKEN: DurableObjectNamespace<ApnsTokenDO>;
  AGENT_SET: DurableObjectNamespace<AgentSetDO>;
  DEVICE_SET_KEY?: string;
  PHONE: DurableObjectNamespace<PhoneDO>;
  OWNER: Pick<DurableObjectNamespace<OwnerDO>, "get" | "idFromName">;
  LINK_CODES: DurableObjectNamespace<LinkCodesDO>;
  FILE_LINK_LIMITER?: RateLimit;
  LIMITS_ENABLED?: string;
  ASSETS: Pick<Fetcher, "fetch">;
  plans?: Plans;
  CONTROL_LABEL?: string;
  OWNER_AUTH?: string;
  OWNER_KEY_HASH?: string;
  SETUP_KEY_HASH?: string;
}
