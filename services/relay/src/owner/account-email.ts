import type { Env } from "../env.ts";
import type { OwnerAuth } from "./owner-auth.ts";
import type { OwnerSession } from "./owner-session.ts";

export async function saveAccountEmail(env: Env, auth: OwnerAuth, { accountId, accountLabel }: OwnerSession): Promise<void> {
  const isRealEmail = auth.kind === "clerk";
  if (isRealEmail && accountLabel !== null) await env.OWNER.get(env.OWNER.idFromName(accountId)).saveAccountEmail(accountLabel);
}

export async function findAccountEmail(env: Env, accountId: string): Promise<string | null> {
  try {
    return await env.OWNER.get(env.OWNER.idFromName(accountId)).findAccountEmail();
  } catch {
    console.warn("Account email unreadable");
    return null;
  }
}
