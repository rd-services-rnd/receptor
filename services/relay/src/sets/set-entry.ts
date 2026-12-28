import { isJsonObject } from "../shared/logic.ts";
import { isAllowed, isSignedOut, type Member, toSignedOut } from "./set-members.ts";
import { parseReads, type Reads } from "./set-reads.ts";
import { isComplete, parseSignIns, type SignIn, UNFINISHED_SIGN_IN_ID } from "./set-sign-ins.ts";
import { isRoster } from "./stored-members.ts";

export enum SetKey {
  State = "set",
  Record = "record",
  SignIns = "sign_ins",
  Flow = "flow",
  FlowEndsAt = "flow_ends_at",
}

export interface SetEntry {
  account: string;
  members: Member[];
  reads: Reads;
  signIns: SignIn[];
}

export class SetEntryStore {
  constructor(private readonly kv: SyncKvStorage) {}

  find(): SetEntry | null {
    const value = this.kv.get<unknown>(SetKey.State);
    if (value === undefined) return null;
    if (!isJsonObject(value) || typeof value.account !== "string" || !isRoster(value.members)) throw new Error("Unreadable device set");
    return { account: value.account, members: value.members, reads: parseReads(value.reads), signIns: parseSignIns(this.kv.get<unknown>(SetKey.SignIns)) };
  }

  savePhones({ account, members, reads }: SetEntry): void {
    this.kv.put(SetKey.State, { account, members, reads });
  }

  saveSignIns(signIns: readonly SignIn[]): void {
    this.kv.put(SetKey.SignIns, signIns);
  }
}

export interface SettledEntry {
  entry: SetEntry;
  left: Member[];
  lost: Member[];
}

export function settle({ account, members, reads, signIns }: SetEntry): SettledEntry {
  const known = signIns.length === 0 ? [UNFINISHED_SIGN_IN_ID] : signIns.map(({ id }) => id);
  const narrowed = members.map((member) => ({ ...member, seals: Object.fromEntries(known.filter((id) => isAllowed(member, id)).map((id) => [id, member.seals[id]])) }));
  const isUnreachable = (member: Member) => Object.keys(member.seals).length === 0;
  const isLost = (member: Member) => !isSignedOut(member) && !isUnreachable(member) && Object.values(member.seals).every((seal) => seal === null);
  const kept = narrowed.filter((member) => !isUnreachable(member)).map((member) => isLost(member) ? toSignedOut(member) : member);
  const isUseful = (signIn: SignIn) => !isComplete(signIn) || kept.some((member) => isAllowed(member, signIn.id));
  const useful = signIns.filter(isUseful);
  return {
    entry: { account, members: kept, reads: keepReads(reads, kept), signIns: useful.some(isComplete) ? useful : signIns },
    left: narrowed.filter(isUnreachable), lost: narrowed.filter(isLost),
  };
}

function keepReads(reads: Reads, members: readonly Member[]): Reads {
  const isKept = ([phoneId]: [string, unknown]) => members.some((member) => member.phoneId === phoneId);
  return { ...reads, pending: Object.fromEntries(Object.entries(reads.pending).filter(isKept)) };
}

function isUsable(member: Member, signIns: readonly SignIn[]): boolean {
  return signIns.length === 0 || signIns.some((signIn) => isComplete(signIn) && isAllowed(member, signIn.id));
}

export function listUsable({ members, signIns }: SetEntry): Member[] {
  return members.filter((member) => isUsable(member, signIns));
}

export function hasLivePhone({ members }: SetEntry, { id, grant }: SignIn): boolean {
  return grant !== null && members.some((member) => isAllowed(member, id) && !isSignedOut(member));
}

export function isAnyoneSignedIn({ members, signIns }: SetEntry): boolean {
  return members.some((member) => isUsable(member, signIns) && !isSignedOut(member));
}
