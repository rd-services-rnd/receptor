export const PHONE_REFRESH_MS = 28_000;

export enum RenameResult {
  Renamed = "renamed",
  Taken = "taken",
  Unusable = "unusable",
  Unknown = "unknown",
}

export enum TokensEnd {
  Saved = "saved",
  Ended = "ended",
  Replaced = "replaced",
  Awaiting = "awaiting",
}

export interface Seal {
  sealed: string;
  sender?: string;
}

export interface PhoneIssue {
  connectionRef?: string;
  expiresAtMs: number;
  seals: Record<string, Seal>;
}

export type PhoneAccess =
  | { kind: "active"; tokenRef: string; expiresAtMs: number }
  | { kind: "refreshing"; tokenRef: string; expiresAtMs: number; lock: string; deadlineMs: number }
  | { kind: "signed_out" };

export interface Member {
  connectionRef?: string;
  membership: string;
  joinedAtMs: number;
  phoneId: string;
  device: string;
  name: string;
  access: PhoneAccess;
  seals: Record<string, Seal | null>;
}

const MAX_HANDLE = 64;
const HANDLE = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

export function isHandle(value: unknown): value is string {
  return typeof value === "string" && value !== "all" && value.length <= MAX_HANDLE && HANDLE.test(value);
}

export function buildHandle(name: string, members: readonly Pick<Member, "device">[]): string {
  const base = name.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "phone";
  for (let n = 1; ; n++) {
    const suffix = n === 1 ? "" : "-" + n;
    const device = base.slice(0, MAX_HANDLE - suffix.length).replace(/-$/, "") + suffix;
    if (isHandle(device) && !members.some(m => m.device === device)) return device;
  }
}

export function toEmptySeals(seals: Record<string, Seal | null>): Record<string, null> {
  return Object.fromEntries(Object.keys(seals).map((id) => [id, null]));
}

export function toSignedOut(member: Member): Member {
  return { ...member, access: { kind: "signed_out" }, seals: toEmptySeals(member.seals) };
}

export function isAllowed({ seals }: Pick<Member, "seals">, signInId: string): boolean {
  return Object.hasOwn(seals, signInId);
}

export function isSignedOut({ access }: Pick<Member, "access">): boolean {
  return access.kind === "signed_out";
}

export function toIssued(member: Member, { connectionRef, expiresAtMs, seals }: PhoneIssue, allowedIds: readonly string[]): Member {
  const held = Object.fromEntries(allowedIds.map((id) => [id, seals[id] ?? null]));
  const tokenRef = findTokenRef(held);
  if (tokenRef === null) return toSignedOut({ ...member, seals: held });
  return { ...member, ...(connectionRef && { connectionRef }), access: { kind: "active", tokenRef, expiresAtMs }, seals: held };
}

export function findTokenRef(seals: Record<string, Seal | null>): string | null {
  return Object.values(seals).find((seal) => seal !== null)?.sealed ?? null;
}
