import { ACCOUNT_PHONES_MAX, findReplacedPhone, type PhoneLinkChoice } from "./account-phones.ts";
import type { Env } from "../env.ts";
import type { OwnerDO } from "./owner.ts";

export type AccountLinkResult = { kind: "linked" } | { kind: "unknown" } | { kind: "full" };

export function isAccountFull(phones: string[], choice: PhoneLinkChoice): boolean {
  const isReplacing = choice.kind === "replace" && phones.includes(choice.phoneId);
  return !isReplacing && phones.length >= ACCOUNT_PHONES_MAX;
}

export async function linkAccountPhone(env: Env, accountId: string, phoneId: string, choice: PhoneLinkChoice, joinsAgents = false): Promise<AccountLinkResult> {
  const owner = env.OWNER.get(env.OWNER.idFromName(accountId));
  const replacing = findReplacedPhone(await owner.listPhones(), phoneId, choice.kind === "replace" ? choice.phoneId : null);
  const isReleased = replacing !== null && await env.PHONE.get(env.PHONE.idFromName(replacing)).releaseOwnerToReplacement(accountId, phoneId);
  const added = await owner.addPhoneInPlaceOf(phoneId, replacing);
  if (added.kind === "full") return { kind: "full" };
  const linked = await env.PHONE.get(env.PHONE.idFromName(phoneId)).linkOwner(accountId);
  if (linked.kind === "unknown") {
    await undoAccountLink(env, owner, accountId, phoneId, added.replaced, isReleased);
    return linked;
  }
  if (await owner.isBlocked()) {
    await env.PHONE.get(env.PHONE.idFromName(phoneId)).releaseOwner(accountId);
    await owner.removePhone(phoneId);
    return { kind: "unknown" };
  }
  if (linked.previous !== null && linked.previous !== accountId) {
    await env.OWNER.get(env.OWNER.idFromName(linked.previous)).removePhone(phoneId);
  }
  if (added.replaced !== null) await (joinsAgents ? owner.removeReplacedPhoneFromAgents(added.replaced) : owner.removePhoneFromAgents(added.replaced));
  return { kind: "linked" };
}

async function undoAccountLink(
  env: Env, owner: DurableObjectStub<OwnerDO>, accountId: string, phoneId: string, replaced: string | null, isReleased: boolean,
): Promise<void> {
  if (replaced === null) return owner.removePhone(phoneId);
  const restored = await owner.addPhoneInPlaceOf(replaced, phoneId);
  if (restored.kind === "added" && isReleased) await env.PHONE.get(env.PHONE.idFromName(replaced)).restoreOwnerReleasedTo(accountId, phoneId);
}
