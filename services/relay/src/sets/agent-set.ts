import { checkUnattended } from "../approval/unattended-approval.ts";
import { randomHex } from "../shared/logic.ts";
import { toUtcDate } from "../usage/meter.ts";
import { hasLivePhone, listUsable, type SetEntry } from "./set-entry.ts";
import { SetJoins } from "./set-joins.ts";
import { isAllowed, isHandle, isSignedOut, type Member, PHONE_REFRESH_MS, type PhoneIssue, RenameResult, type Seal, toIssued, TokensEnd } from "./set-members.ts";
import { beginCall, endCall } from "./set-reads.ts";
import { addCall } from "./set-record.ts";
import { isComplete, type SignIn, toUsed } from "./set-sign-ins.ts";

const REFRESH_MARGIN_MS = 30_000;
const NONCE_BYTES = 16;

export type SelectedMember = Pick<Member, "phoneId" | "device" | "membership">;

interface HeldTokens extends Seal {
  tokenRef: string;
  locked: string;
}

export type Checkout =
  | HeldTokens & { kind: "access" }
  | HeldTokens & { kind: "refresh"; lock: string; deadlineMs: number }
  | { kind: "busy" | "signed_out" };

export class AgentSetDO extends SetJoins {
  async alarm(): Promise<void> {
    await super.alarm();
    const account = this.findEntry()?.account;
    const { name } = this.ctx.id;
    if (account === undefined || name === undefined) return;
    for (const question of this.questions.listDue()) {
      this.questions.postpone(question.nonce);
      try {
        await checkUnattended(this.env, this, { id: name, account }, question);
      } catch {
        console.warn("Unattended approval not checked; it will be tried again");
      }
    }
    if (this.findEntry()) await this.armAlarm();
  }

  private findSignedIn(generation: string): { entry: SetEntry; signIn: SignIn } | null {
    const entry = this.findEntry();
    const signIn = entry?.signIns.find((each) => each.profile.generation === generation && isComplete(each) && each.grant !== null);
    return entry && signIn ? { entry, signIn } : null;
  }

  transferMembers(generation: string) {
    const found = this.findSignedIn(generation);
    if (found === null) return null;
    const { entry: { account, members }, signIn } = found;
    return {
      account, members: members.flatMap((member) => {
        const { membership, phoneId, device } = member;
        return isAllowed(member, signIn.id) && !isSignedOut(member) ? [{ membership, phoneId, device }] : [];
      }),
    };
  }

  authoriseRosterAndRetireRetry(generation: string, accessHash: string) {
    const found = this.findSignedIn(generation);
    if (found === null || !hasLivePhone(found.entry, found.signIn)) return null;
    const { entry, signIn } = found;
    if (signIn.retry?.accessHash === accessHash) this.saveSignIns(entry.signIns.map((each) => each === signIn ? { ...each, retry: null } : each));
    return this.findRosterForSignIn(generation);
  }

  roster() {
    const entry = this.findEntry();
    return entry && { account: entry.account, members: listUsable(entry).map((member) => toRosterMember(member, isSignedOut(member))) };
  }

  findRosterForSignIn(generation: string) {
    const found = this.findSignedIn(generation);
    if (found === null) return null;
    const { entry: { account, members }, signIn: { id } } = found;
    return { account, members: members.filter((member) => isAllowed(member, id)).map((member) => toRosterMember(member, isSignedOut(member) || member.seals[id] === null)) };
  }

  checkoutForGrant(phoneId: string, account: string, generation: string): Checkout | null {
    const found = this.findSignedIn(generation);
    if (found?.entry.account !== account) return null;
    const { entry, signIn: { id, profile: { locked } } } = found;
    const member = entry.members.find((each) => each.phoneId === phoneId && isAllowed(each, id));
    const seal = member?.seals[id] ?? null;
    if (member === undefined || member.access.kind === "signed_out" || seal === null) return { kind: "signed_out" };
    const nowMs = Date.now();
    const { access } = member;
    if (access.kind === "refreshing" && nowMs < access.deadlineMs) return { kind: "busy" };
    const { tokenRef, expiresAtMs } = access;
    const held = { ...seal, tokenRef, locked };
    if (access.kind === "active" && expiresAtMs > nowMs + REFRESH_MARGIN_MS) return { kind: "access", ...held };
    const lock = randomHex(NONCE_BYTES);
    const deadlineMs = nowMs + PHONE_REFRESH_MS;
    this.saveMember(entry, member, { ...member, access: { kind: "refreshing", tokenRef, expiresAtMs, lock, deadlineMs } });
    return { kind: "refresh", ...held, lock, deadlineMs };
  }

  private saveMember(entry: SetEntry, member: Member, next: Member): void {
    this.savePhones({ ...entry, members: entry.members.map((each) => each === member ? next : each) });
  }

  async finishRefresh(phoneId: string, lock: string, outcome: PhoneIssue | "signed_out" | "not_sent"): Promise<TokensEnd> {
    const entry = this.findEntry();
    const member = entry?.members.find((each) => each.phoneId === phoneId);
    if (!entry || member?.access.kind !== "refreshing" || member.access.lock !== lock) return TokensEnd.Replaced;
    const isAsked = this.questions.isAsked(phoneId);
    if (outcome === "signed_out" && !isAsked) {
      await this.signOutMember(entry, member);
      return TokensEnd.Ended;
    }
    if (typeof outcome === "string") {
      const { tokenRef, expiresAtMs } = member.access;
      this.saveMember(entry, member, { ...member, access: { kind: "active", tokenRef, expiresAtMs } });
      return isAsked ? TokensEnd.Awaiting : TokensEnd.Saved;
    }
    this.saveMember(entry, member, toIssued(member, outcome, entry.signIns.map(({ id }) => id).filter((id) => isAllowed(member, id))));
    return TokensEnd.Saved;
  }

  async signOut(phoneId: string, tokenRef: string): Promise<TokensEnd> {
    const entry = this.findEntry();
    const member = entry?.members.find((each) => each.phoneId === phoneId);
    if (!entry || !member || member.access.kind === "signed_out") return TokensEnd.Ended;
    if (member.access.tokenRef !== tokenRef) return TokensEnd.Replaced;
    if (member.access.kind === "refreshing" || this.questions.isAsked(phoneId)) return TokensEnd.Awaiting;
    await this.signOutMember(entry, member);
    return TokensEnd.Ended;
  }

  recordCall(nowMs: number, generation: string): void {
    const entry = this.findEntry();
    if (!entry) return;
    this.saveRecord(addCall(this.getRecord(), toUtcDate(nowMs), nowMs));
    this.entries.saveSignIns(entry.signIns.map((signIn) => signIn.profile.generation === generation ? toUsed(signIn, nowMs) : signIn));
  }

  begin(generation: string, selected: SelectedMember, tokenRef: string) {
    const found = this.findSignedIn(generation);
    const member = found?.entry.members.find((each) => each.phoneId === selected.phoneId);
    if (!found || !member || !isAllowed(member, found.signIn.id) || member.access.kind === "signed_out") return null;
    if (selected.device !== member.device || selected.membership !== member.membership) return null;
    if (member.access.kind !== "active" || member.access.tokenRef !== tokenRef || member.access.expiresAtMs <= Date.now()) return TokensEnd.Replaced;
    const { entry } = found;
    const call = beginCall(entry.reads, entry.members, member, Date.now());
    this.savePhones(entry);
    return call && { ...call, membership: member.membership };
  }

  end(id: string, reported: boolean | null): void {
    const entry = this.findEntry();
    if (!entry) return;
    endCall(entry.reads, entry.members, id, reported);
    this.savePhones(entry);
  }

  rename(account: string, phoneId: string, device: string): RenameResult {
    const entry = this.findEntry();
    const member = entry?.members.find((each) => each.phoneId === phoneId);
    if (!entry || !member || entry.account !== account) return RenameResult.Unknown;
    if (!isHandle(device)) return RenameResult.Unusable;
    if (entry.members.some((each) => each !== member && each.device === device)) return RenameResult.Taken;
    this.saveMember(entry, member, { ...member, device });
    return RenameResult.Renamed;
  }
}

function toRosterMember({ phoneId, name, device, membership, connectionRef }: Member, signedOut: boolean) {
  return { phoneId, name, device, membership, connectionRef, signedOut };
}
