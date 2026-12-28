import type { Env } from "../env.ts";
import { buildOverLimitReply, buildRetryReply, OVER_TIER_LIMIT, parseRetryAfterSeconds, TOO_MANY_HANDSHAKES } from "../gateway/retry-reply.ts";
import { RelayRefusalKind } from "../phone/phone-status.ts";
import { UNCOUNTED_WINDOW_SECONDS, UncountedRequest } from "../usage/uncounted-requests.ts";
import { UNAVAILABLE } from "./set-devices.ts";
import { setObject } from "./set-object.ts";
import { type Call, toolError } from "./set-protocol.ts";

export type ToolCallAdmission = { kind: "admitted" } | { kind: "refused"; reply: Response };

interface Caller {
  account: string;
  agentId: string;
  generation: string;
  phoneId: string | null;
}

export async function admitToolCall(env: Env, { account, agentId, generation, phoneId }: Caller, call: Call): Promise<ToolCallAdmission> {
  const nowMs = Date.now();
  const { state, tier } = await env.OWNER.get(env.OWNER.idFromName(account)).admitToolCall(nowMs);
  if (state.kind === "within") {
    await setObject(env, agentId).recordCall(nowMs, generation);
    return { kind: "admitted" };
  }
  if (phoneId !== null) await env.PHONE.get(env.PHONE.idFromName(phoneId)).recordOverLimitCall(account);
  return { kind: "refused", reply: await toOverLimitToolError(call, buildOverLimitReply(OVER_TIER_LIMIT[state.limit][tier], state.retryAfterSeconds)) };
}

export async function answerHandshake(env: Env, account: string, answer: Response): Promise<Response> {
  const isAdmitted = await env.OWNER.get(env.OWNER.idFromName(account)).admitUncounted(UncountedRequest.Handshake, Date.now());
  return isAdmitted ? answer : buildRetryReply(...TOO_MANY_HANDSHAKES, UNCOUNTED_WINDOW_SECONDS);
}

export async function toOverLimitToolError(call: Call, reply: Response): Promise<Response> {
  const text = (await reply.text()).trim();
  return toolError(call, text, { exit_code: UNAVAILABLE, reason: RelayRefusalKind.OverLimit, retry_after_s: parseRetryAfterSeconds(reply.headers.get("Retry-After")) });
}
