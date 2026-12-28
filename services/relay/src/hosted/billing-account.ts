import { hmacSha256Hex, isJsonObject, isSameHex } from "../shared/logic.ts";
import { ACCOUNT_ID } from "../owner/owner-session.ts";

export interface BillingAccountEnv {
  BILLING_ACCOUNT_KEY?: string;
}

export interface BilledAccount {
  accountId: string;
  tag: string;
}

export enum BillingAccountField {
  Account = "receptor_account",
  Tag = "receptor_account_tag",
}

const TAG = /^[0-9a-f]{64}$/;
const TAG_CONTEXT = "receptor-billing-account-v1";

export function buildAccountTag(accountId: string, key: string): Promise<string> {
  return hmacSha256Hex(key, `${TAG_CONTEXT}\n${accountId}`);
}

export async function buildBilledAccountData(accountId: string, key: string): Promise<Record<BillingAccountField, string>> {
  return { [BillingAccountField.Account]: accountId, [BillingAccountField.Tag]: await buildAccountTag(accountId, key) };
}

export function parseBilledAccount(customData: unknown): BilledAccount | null {
  if (!isJsonObject(customData)) return null;
  const accountId = customData[BillingAccountField.Account];
  const tag = customData[BillingAccountField.Tag];
  if (typeof accountId !== "string" || typeof tag !== "string" || !ACCOUNT_ID.test(accountId) || !TAG.test(tag)) return null;
  return { accountId, tag };
}

export async function isBilledAccountTrue(account: BilledAccount, key: string): Promise<boolean> {
  return isSameHex(account.tag, await buildAccountTag(account.accountId, key));
}
