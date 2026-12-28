import { ID_RE } from "../shared/logic.ts";

export const ACCOUNT_PHONES_MAX = 10;

export type PhoneLinkChoice = { kind: "add" } | { kind: "replace"; phoneId: string };

export type AccountPhoneAdd = { kind: "added"; replaced: string | null } | { kind: "full" };

export function findReplacedPhone(phones: string[], phoneId: string, replacing: string | null): string | null {
  return replacing !== null && replacing !== phoneId && phones.includes(replacing) ? replacing : null;
}

export function parseStoredPhones(stored: unknown): string[] {
  const phones = Array.isArray(stored) ? stored.filter((id): id is string => typeof id === "string" && ID_RE.test(id)) : [];
  return [...new Set(phones)].slice(0, ACCOUNT_PHONES_MAX);
}

export function parsePhoneLinkChoice(value: string | null): PhoneLinkChoice | null {
  if (value === null || value === "" || value === "new") return { kind: "add" };
  return ID_RE.test(value) ? { kind: "replace", phoneId: value } : null;
}
